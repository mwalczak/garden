//! Photo files: checked, turned upright, scaled down and kept in a directory as `<garden>/<photo>.jpg`, with a small
//! version next to it. Everything is encoded anew, which drops the metadata (a phone writes the place in it).
use std::{
    io::{Cursor, ErrorKind},
    path::{Path, PathBuf},
    time::Duration,
};

use anyhow::Context;
use axum::extract::multipart::{Field, MultipartError};
use image::{DynamicImage, ImageDecoder, ImageEncoder, ImageReader, Limits, codecs::jpeg::JpegEncoder};
use tokio::{
    sync::{Semaphore, SemaphorePermit},
    time::timeout,
};
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};

/// The longer side of a kept photo, in pixels: fills the screen of a phone, about 0.5 MB. The apps scale photos down to
/// it before sending (`Pictures.kt`, `shrink.ts`).
const FULL_SIDE: u32 = 1920;
const SMALL_SIDE: u32 = 480;
/// Memory for one decoded photo: about 42 megapixels.
const MAX_DECODED_BYTES: u64 = 128 * 1024 * 1024;
/// How many uploads are in memory at a time; the others wait before their files are read.
const UPLOADS: usize = 4;
const MAX_WAIT: Duration = Duration::from_secs(45);
const MAX_UPLOAD_TIME: Duration = Duration::from_secs(5 * 60);

pub struct PhotoStore {
    dir: PathBuf,
    /// One photo is decoded at a time, to bound the memory.
    decoding: Semaphore,
    uploads: Semaphore,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Version {
    Full,
    Small,
}

impl PhotoStore {
    /// Fails when the directory can't be written to.
    pub fn new(dir: impl Into<PathBuf>) -> anyhow::Result<Self> {
        let dir = dir.into();
        let probe = dir.join(".writable");
        std::fs::create_dir_all(&dir)
            .and_then(|()| std::fs::write(&probe, b""))
            .and_then(|()| std::fs::remove_file(&probe))
            .with_context(|| format!("PHOTOS_DIR {} is not writable", dir.display()))?;
        Ok(Self { dir, decoding: Semaphore::new(1), uploads: Semaphore::new(UPLOADS) })
    }

    /// Reads a form that has a photo in it with `read`, once there is room for it in memory. Keep the permit until the
    /// photo is saved. Refusals are for a while only (503), so the Android app sends the photo again.
    pub async fn receive<T>(&self, read: impl Future<Output = ApiResult<T>>) -> ApiResult<(T, SemaphorePermit<'_>)> {
        let place = timeout(MAX_WAIT, self.uploads.acquire())
            .await
            .map_err(|_| ApiError::Unavailable("too many photos are being sent; try again in a moment".to_owned()))?
            .context("the semaphore is never closed")?;
        let form = timeout(MAX_UPLOAD_TIME, read)
            .await
            .map_err(|_| ApiError::Unavailable("the photo took too long to arrive; try again".to_owned()))??;
        Ok((form, place))
    }

    /// Room for drawing one icon, which waits for photos as they wait for it.
    pub async fn drawing(&self) -> anyhow::Result<SemaphorePermit<'_>> {
        self.decoding.acquire().await.context("the semaphore is never closed")
    }

    fn path(&self, garden_id: Uuid, id: Uuid, version: Version) -> PathBuf {
        let suffix = if version == Version::Small { "-small" } else { "" };
        self.dir.join(garden_id.to_string()).join(format!("{id}{suffix}.jpg"))
    }

    /// Keeps a photo and returns its width and height.
    pub async fn save(&self, garden_id: Uuid, id: Uuid, file: Vec<u8>) -> ApiResult<(u32, u32)> {
        let _permit = self.decoding.acquire().await.context("the semaphore is never closed")?;
        let full = self.path(garden_id, id, Version::Full);
        let small = self.path(garden_id, id, Version::Small);
        tokio::task::spawn_blocking(move || {
            let (photo, icc) = decode(file).map_err(|e| {
                tracing::info!(error = %e, "photo refused");
                ApiError::bad_request("the file is not a JPEG, PNG or WebP image, or is too large")
            })?;
            let photo = shrink(photo, FULL_SIDE);
            let write = |path: &Path, photo: &DynamicImage, quality| -> anyhow::Result<()> {
                std::fs::write(path, encode(photo, quality, icc.clone())?)
                    .with_context(|| format!("writing {}", path.display()))
            };
            std::fs::create_dir_all(full.parent().expect("has a directory"))
                .context("making the garden's directory")?;
            write(&full, &photo, 80)?;
            let size = (photo.width(), photo.height());
            write(&small, &shrink(photo, SMALL_SIDE), 80)?;
            Ok(size)
        })
        .await
        .context("saving a photo")?
    }

    /// The JPEG file; `None` if it is missing.
    pub async fn read(&self, garden_id: Uuid, id: Uuid, version: Version) -> anyhow::Result<Option<Vec<u8>>> {
        match tokio::fs::read(self.path(garden_id, id, version)).await {
            Ok(file) => Ok(Some(file)),
            Err(e) if e.kind() == ErrorKind::NotFound => Ok(None),
            Err(e) => Err(e).context("reading a photo"),
        }
    }

    fn pdf_path(&self, garden_id: Uuid, id: Uuid) -> PathBuf {
        self.dir.join(garden_id.to_string()).join(format!("{id}.pdf"))
    }

    /// Keeps a document as it is.
    pub async fn save_pdf(&self, garden_id: Uuid, id: Uuid, file: Vec<u8>) -> anyhow::Result<()> {
        let path = self.pdf_path(garden_id, id);
        tokio::fs::create_dir_all(path.parent().expect("has a directory"))
            .await
            .context("making the garden's directory")?;
        tokio::fs::write(&path, file).await.with_context(|| format!("writing {}", path.display()))
    }

    /// The document; `None` if it is missing.
    pub async fn read_pdf(&self, garden_id: Uuid, id: Uuid) -> anyhow::Result<Option<Vec<u8>>> {
        match tokio::fs::read(self.pdf_path(garden_id, id)).await {
            Ok(file) => Ok(Some(file)),
            Err(e) if e.kind() == ErrorKind::NotFound => Ok(None),
            Err(e) => Err(e).context("reading a document"),
        }
    }

    /// Removes the files of a photo or a document. A file that stays behind harms nobody, so a failure is only logged.
    pub async fn remove(&self, garden_id: Uuid, id: Uuid) {
        for version in [Version::Full, Version::Small] {
            log_failure(tokio::fs::remove_file(self.path(garden_id, id, version)).await);
        }
        log_failure(tokio::fs::remove_file(self.pdf_path(garden_id, id)).await);
    }

    /// Removes the files of a deleted garden.
    pub async fn remove_garden(&self, garden_id: Uuid) {
        log_failure(tokio::fs::remove_dir_all(self.dir.join(garden_id.to_string())).await);
    }
}

/// The file in a form, collected in place: `Field::bytes` would need twice the memory.
pub async fn read_file(mut field: Field<'_>) -> Result<Vec<u8>, MultipartError> {
    let mut file = Vec::new();
    while let Some(chunk) = field.chunk().await? {
        file.extend_from_slice(&chunk);
    }
    Ok(file)
}

fn log_failure(result: std::io::Result<()>) {
    if let Err(e) = result
        && e.kind() != ErrorKind::NotFound
    {
        tracing::warn!(error = %e, "photo files not removed");
    }
}

/// The upright picture and its colour profile.
fn decode(file: Vec<u8>) -> image::ImageResult<(DynamicImage, Option<Vec<u8>>)> {
    let mut reader = ImageReader::new(Cursor::new(file)).with_guessed_format()?;
    let mut limits = Limits::default();
    limits.max_alloc = Some(MAX_DECODED_BYTES);
    reader.limits(limits);
    let mut decoder = reader.into_decoder()?;
    if decoder.total_bytes() > MAX_DECODED_BYTES {
        return Err(image::ImageError::Limits(image::error::LimitError::from_kind(
            image::error::LimitErrorKind::InsufficientMemory,
        )));
    }
    let orientation = decoder.orientation()?;
    let icc = decoder.icc_profile()?;
    let mut photo = DynamicImage::from_decoder(decoder)?;
    photo.apply_orientation(orientation);
    Ok((photo, icc))
}

fn shrink(photo: DynamicImage, side: u32) -> DynamicImage {
    if photo.width().max(photo.height()) > side { photo.thumbnail(side, side) } else { photo }
}

fn encode(photo: &DynamicImage, quality: u8, icc: Option<Vec<u8>>) -> anyhow::Result<Vec<u8>> {
    let photo = photo.to_rgb8();
    let mut out = Vec::new();
    let mut encoder = JpegEncoder::new_with_quality(&mut out, quality);
    if let Some(icc) = icc {
        // Only a missing profile is at stake, so the photo is kept without it.
        encoder.set_icc_profile(icc).ok();
    }
    encoder.write_image(&photo, photo.width(), photo.height(), image::ExtendedColorType::Rgb8)?;
    Ok(out)
}
