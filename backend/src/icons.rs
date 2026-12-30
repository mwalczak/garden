//! Icons sent as SVG or PNG. Only a picture drawn anew from them is kept, so nothing else in the file reaches anybody.
use std::{collections::HashSet, io::Cursor};

use image::{ImageFormat, ImageReader, Limits, RgbaImage, imageops};
use resvg::{
    tiny_skia::{Pixmap, Transform},
    usvg::{self, roxmltree},
};
use sha2::{Digest, Sha256};

/// The side of a kept icon in pixels: twice the largest mark on a phone's plan.
pub const SIDE: u32 = 192;
pub const MAX_FILE: usize = 1024 * 1024;
const MAX_SVG: usize = 256 * 1024;
const MAX_PNG_SIDE: u32 = 2048;
/// Together they bound how much one SVG can grow while it is drawn.
const MAX_NODES: u32 = 4000;
const MAX_USES: usize = 100;

const SVG: &str = "http://www.w3.org/2000/svg";
/// What pictures are drawn with. Text needs fonts, and `image` other files.
const ELEMENTS: [&str; 22] = [
    "svg",
    "g",
    "path",
    "rect",
    "circle",
    "ellipse",
    "line",
    "polyline",
    "polygon",
    "defs",
    "symbol",
    "use",
    "linearGradient",
    "radialGradient",
    "stop",
    "clipPath",
    "mask",
    "style",
    "title",
    "desc",
    "metadata",
    "switch",
];

#[derive(Debug)]
pub struct Picture {
    pub png: Vec<u8>,
    pub hash: String,
}

/// Draws an icon from the content of an SVG or PNG file. An error says what is wrong with the file.
pub fn draw(file: &[u8]) -> Result<Picture, String> {
    if file.len() > MAX_FILE {
        return Err("the file is too large (at most 1 MB)".to_owned());
    }
    let picture = if file.starts_with(b"\x89PNG") { from_png(file)? } else { from_svg(file)? };
    if picture.pixels().all(|p| p.0[3] < 16) {
        return Err("nothing can be seen in the picture; letters in an SVG must be turned into paths".to_owned());
    }
    let mut png = Vec::new();
    picture.write_to(&mut Cursor::new(&mut png), ImageFormat::Png).map_err(|e| e.to_string())?;
    let hash = hex::encode(&Sha256::digest(&png)[..16]);
    Ok(Picture { png, hash })
}

fn from_png(file: &[u8]) -> Result<RgbaImage, String> {
    let mut reader = ImageReader::with_format(Cursor::new(file), ImageFormat::Png);
    let mut limits = Limits::default();
    limits.max_image_width = Some(MAX_PNG_SIDE);
    limits.max_image_height = Some(MAX_PNG_SIDE);
    reader.limits(limits);
    let picture =
        reader.decode().map_err(|_| format!("the PNG can't be read, or is larger than {MAX_PNG_SIDE} pixels"))?;
    if picture.width().max(picture.height()) < 24 {
        return Err("the PNG is too small (at least 24 pixels)".to_owned());
    }
    let fitted = picture.resize(SIDE, SIDE, imageops::FilterType::Lanczos3).to_rgba8();
    let mut square = RgbaImage::new(SIDE, SIDE);
    let (x, y) = ((SIDE - fitted.width()) / 2, (SIDE - fitted.height()) / 2);
    imageops::replace(&mut square, &fitted, x.into(), y.into());
    Ok(square)
}

fn from_svg(file: &[u8]) -> Result<RgbaImage, String> {
    let text = std::str::from_utf8(file).map_err(|_| "the file is neither a PNG nor an SVG".to_owned())?;
    if text.len() > MAX_SVG {
        return Err("the SVG is too large (at most 256 kB)".to_owned());
    }
    // Without a DTD, so without entities.
    let options = roxmltree::ParsingOptions { allow_dtd: false, nodes_limit: MAX_NODES, ..Default::default() };
    let document = roxmltree::Document::parse_with_options(text, options)
        .map_err(|e| format!("the SVG can't be read or is too complicated: {e}"))?;
    check(&document)?;
    let tree = usvg::Tree::from_xmltree(&document, &usvg::Options::default())
        .map_err(|e| format!("the SVG can't be drawn: {e}"))?;
    let (width, height) = (tree.size().width(), tree.size().height());
    let scale = SIDE as f32 / width.max(height);
    let place = Transform::from_scale(scale, scale)
        .post_translate((SIDE as f32 - width * scale) / 2.0, (SIDE as f32 - height * scale) / 2.0);
    let mut drawing = Pixmap::new(SIDE, SIDE).expect("has a size");
    resvg::render(&tree, place, &mut drawing.as_mut());
    let pixels = drawing.pixels().iter().flat_map(|p| {
        let c = p.demultiply();
        [c.red(), c.green(), c.blue(), c.alpha()]
    });
    Ok(RgbaImage::from_raw(SIDE, SIDE, pixels.collect()).expect("has all its pixels"))
}

/// Refuses whatever could run, or lead out of the file, though none of it would reach the drawing.
fn check(document: &roxmltree::Document) -> Result<(), String> {
    let root = document.root_element();
    if root.tag_name().name() != "svg" || root.tag_name().namespace() != Some(SVG) {
        return Err("the file is neither a PNG nor an SVG".to_owned());
    }
    let mut uses = Vec::new();
    for node in document.descendants() {
        if node.is_pi() {
            return Err("the SVG has a processing instruction".to_owned());
        }
        if !node.is_element() {
            continue;
        }
        let name = node.tag_name().name();
        // Drawing programs leave elements of their own, which aren't drawn.
        let foreign = node.tag_name().namespace().is_some_and(|n| n != SVG);
        if name.eq_ignore_ascii_case("script") || !foreign && !ELEMENTS.contains(&name) {
            return Err(format!("<{name}> is not allowed in an icon"));
        }
        for attribute in node.attributes() {
            let (key, value) = (attribute.name(), attribute.value());
            if key.len() > 2 && key.get(..2).is_some_and(|k| k.eq_ignore_ascii_case("on")) {
                return Err(format!("the attribute {key} is not allowed in an icon"));
            }
            if key == "href" && !foreign && !value.trim_start().starts_with('#') || leads_out(value) {
                return Err("the SVG refers to something outside the file".to_owned());
            }
        }
        if name == "style" && node.descendants().filter_map(|n| n.text()).any(leads_out) {
            return Err("the SVG refers to something outside the file".to_owned());
        }
        if name == "use" {
            uses.extend(
                node.attributes().find(|a| a.name() == "href").map(|a| a.value().trim().trim_start_matches('#')),
            );
        }
    }
    // One copy of copies of copies would grow without end.
    let copying: HashSet<&str> = document
        .descendants()
        .filter(|n| n.descendants().any(|d| d.tag_name().name() == "use"))
        .filter_map(|n| n.attribute("id"))
        .collect();
    if uses.len() > MAX_USES || uses.iter().any(|id| copying.contains(id)) {
        return Err("the SVG is too complicated: <use> of <use>".to_owned());
    }
    Ok(())
}

fn leads_out(value: &str) -> bool {
    let value = value.to_ascii_lowercase();
    value.contains("@import")
        || value.contains('\\')
        || value.split("url(").skip(1).any(|rest| !rest.trim_start_matches([' ', '"', '\'']).starts_with('#'))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn svg(content: &str) -> String {
        format!(
            r#"<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 20 10">{content}</svg>"#
        )
    }

    #[test]
    fn drawn_in_the_middle_of_a_square() {
        let picture = draw(svg(r##"<rect width="20" height="10" fill="#ff0000"/>"##).as_bytes()).unwrap();
        let drawn = image::load_from_memory(&picture.png).unwrap().to_rgba8();
        assert_eq!(drawn.dimensions(), (SIDE, SIDE));
        assert_eq!((drawn.get_pixel(96, 96).0, drawn.get_pixel(96, 20).0[3]), ([255, 0, 0, 255], 0));
        // The same picture sent as PNG is the same icon.
        assert_eq!(draw(&picture.png).unwrap().hash, picture.hash);
        let mut small = Vec::new();
        RgbaImage::from_pixel(30, 60, image::Rgba([0, 0, 255, 255]))
            .write_to(&mut Cursor::new(&mut small), ImageFormat::Png)
            .unwrap();
        let drawn = image::load_from_memory(&draw(&small).unwrap().png).unwrap().to_rgba8();
        assert_eq!((drawn.get_pixel(96, 5).0, drawn.get_pixel(20, 96).0[3]), ([0, 0, 255, 255], 0));
    }

    #[test]
    fn copies_and_gradients_are_drawn() {
        let content = r##"<defs><linearGradient id="a"><stop stop-color="green"/></linearGradient><g id="leaf"><circle cx="5" cy="5" r="4" fill="url(#a)"/></g></defs>
            <use href="#leaf"/><use xlink:href="#leaf" x="10"/>"##;
        assert!(draw(svg(content).as_bytes()).is_ok());
    }

    #[test]
    fn what_could_do_harm_is_refused() {
        let shape = r#"<rect width="9" height="9"/>"#;
        for (content, message) in [
            ("<script>alert(1)</script>", "<script>"),
            ("<foreignObject/>", "<foreignObject>"),
            (r#"<image href="data:image/png;base64,AAAA"/>"#, "<image>"),
            (r#"<rect width="9" height="9" onload="x()"/>"#, "onload"),
            (r#"<use href="https://example.com/a.svg#b"/>"#, "outside"),
            (r#"<use xlink:href="a.svg#b"/>"#, "outside"),
            (r#"<rect width="9" height="9" fill="url(https://example.com/#a)"/>"#, "outside"),
            (r#"<rect width="9" height="9" style="fill: URL( 'a.svg#b')"/>"#, "outside"),
            ("<style>@import 'https://example.com/a.css';</style>", "outside"),
            (r##"<g id="a"><use href="#b"/></g><g id="b"/><use href="#a"/>"##, "complicated"),
            ("<g/>", "nothing can be seen"),
        ] {
            let error = draw(svg(&format!("{content}{}", if content == "<g/>" { "" } else { shape })).as_bytes());
            let error = error.unwrap_err();
            assert!(error.contains(message), "{content}: {error}");
        }
        let entities = r#"<!DOCTYPE svg [<!ENTITY a "aaaa">]><svg xmlns="http://www.w3.org/2000/svg">&a;</svg>"#;
        for file in [
            entities.as_bytes(),
            b"\x89PNG broken",
            b"<html/>",
            b"\xff\xd8\xff",
            b"",
            svg(&shape.repeat(5000)).as_bytes(),
        ] {
            assert!(draw(file).is_err());
        }
    }
}
