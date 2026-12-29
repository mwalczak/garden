package com.mwalczak.garden.data

/** The parts of the app in which the whole garden is searched, in the order they are shown. */
enum class Module(val label: String) {
    Plants("Rośliny"), Sections("Strefy i skrzynie"), Photos("Zdjęcia"), Works("Prace"), Journal("Wpisy dziennika"),
    Health("Zdrowie"), Products("Środki"), Equipment("Sprzęt"), Shopping("Zakupy")
}

/** Something that can be found in the garden. */
sealed interface Found {
    val module: Module
    val key: String

    /** A plant with a name or a note of its own, or without `plant` the species. */
    data class OfPlant(val species: Species, val plant: Plant? = null) : Found {
        override val module get() = Module.Plants
        override val key get() = plant?.id ?: species.id
    }
    data class OfSection(val section: GardenSection) : Found {
        override val module get() = Module.Sections
        override val key get() = section.id
    }
    data class OfBed(val bed: Bed) : Found {
        override val module get() = Module.Sections
        override val key get() = bed.id
    }
    data class OfPhoto(val shown: ShownPhoto) : Found {
        override val module get() = Module.Photos
        override val key get() = shown.photo.id
    }
    data class OfTask(val task: Task) : Found {
        override val module get() = Module.Works
        override val key get() = task.id
    }
    /** A work of a month, of one year or of many. */
    data class OfMonth(val month: Int, val work: MonthWork) : Found {
        override val module get() = Module.Works
        override val key get() = work.id
    }
    data class OfEvent(val event: GardenEvent) : Found {
        override val module get() = Module.Journal
        override val key get() = event.id
    }
    data class OfSighting(val sighting: Sighting) : Found {
        override val module get() = Module.Journal
        override val key get() = sighting.id
    }
    data class OfNote(val note: SeasonNote) : Found {
        override val module get() = Module.Journal
        override val key get() = note.id
    }
    data class OfRecord(val record: HealthRecord) : Found {
        override val module get() = Module.Health
        override val key get() = record.id
    }
    /** A pest or a disease on the list, not seen in the garden yet. */
    data class OfProblem(val problem: Problem) : Found {
        override val module get() = Module.Health
        override val key get() = problem.id
    }
    data class OfProduct(val product: Product) : Found {
        override val module get() = Module.Products
        override val key get() = product.id
    }
    data class OfEquipment(val equipment: Equipment) : Found {
        override val module get() = Module.Equipment
        override val key get() = equipment.id
    }
    data class OfShopping(val item: ShoppingItem) : Found {
        override val module get() = Module.Shopping
        override val key get() = item.id
    }
}

/** Everything in a garden with its words, made ready once so that each letter typed only compares them. */
class Index(snapshot: Snapshot, photos: List<ShownPhoto>) {
    private class Words(val found: Found, name: String, all: String) {
        val name = plain(name)
        val all = plain("$name $all")
    }

    private val words: List<Words> = with(snapshot) {
        fun tagsOn(kind: MarkKind, id: String) = tagsOf(Marked(kind, id)).joinToString(" ") { "#${it.name}" }
        fun the(found: Found, name: String, vararg more: String?) = Words(found, name, more.filterNotNull().joinToString(" "))
        val ofPhoto = photoWords()
        val ofSpecies = garden.species.filter { it.name != UNKNOWN_SPECIES }.sortedWith(byName).map { the(Found.OfPlant(it), it.name, it.kind.label, it.notes, tagsOn(MarkKind.Species, it.id)) }
        // Others of the same species are found under its name.
        val ofPlants = plants.values.mapNotNull { plant ->
            val species = species[plant.speciesId] ?: return@mapNotNull null
            val own = listOfNotNull(plant.temporaryName, plant.notes, tagsOn(MarkKind.Plant, plant.id).ifEmpty { null })
            if (own.isEmpty()) null else the(Found.OfPlant(species, plant), plant.temporaryName ?: species.name, *own.toTypedArray())
        }
        ofSpecies + ofPlants +
            garden.sections.map { the(Found.OfSection(it), it.title, "Strefa ${it.number}") } + beds.map { the(Found.OfBed(it), it.name, *it.crops.map { crop -> species[crop.speciesId]?.name }.toTypedArray()) } +
            photos.filter { !it.photo.ofThing }.sortedByDescending { it.photo.takenOn }.map { the(Found.OfPhoto(it), "", ofPhoto(it.photo), tagsOn(MarkKind.Photo, it.photo.id)) } +
            allTasks.sortedByDescending { it.doneOn ?: it.dueOn }.sortedBy { it.doneOn != null }
                .map { the(Found.OfTask(it), it.heading().first, it.kind.label, it.notes, placeOf(it), equipmentOf(it)?.name, tagsOn(MarkKind.Task, it.id)) } +
            months.flatMap { month -> month.entries.map { the(Found.OfMonth(month.month, it), it.work) } } +
            events.sortedByDescending { it.day }.map { the(Found.OfEvent(it), it.name, it.notes, nameOf(it.subject), tagsOn(MarkKind.Event, it.id)) } +
            sightings.map { the(Found.OfSighting(it), it.title, tagsOn(MarkKind.Sighting, it.id)) } +
            seasonNotes.sortedByDescending { it.year }.map { the(Found.OfNote(it), it.text, nameOf(it.subject)) } +
            health.history(HistoryFilter()).map { the(Found.OfRecord(it), "", words(it)) } +
            health.problems.filter { !health.inHistory(it.id) }.map { the(Found.OfProblem(it), it.name, it.kind.label, it.notes) } +
            health.products.map { the(Found.OfProduct(it), it.name, it.words) } +
            equipment.map { the(Found.OfEquipment(it), it.name, it.words) } +
            shopping.sortedBy { it.boughtOn != null }.map { the(Found.OfShopping(it), it.name, it.notes) }
    }

    /** What has all of the words, whatever their order, case and accents; in each module first that named so. */
    fun find(query: String): Map<Module, List<Found>> {
        val wanted = plain(query.trim()).split(' ').filter { it.isNotEmpty() }
        if (wanted.sumOf { it.length } < SHORTEST) return emptyMap()
        return words.filter { one -> wanted.all { it in one.all } }.sortedBy { one -> !wanted.all { it in one.name } }.map { it.found }.groupBy { it.module }.toSortedMap()
    }

    companion object {
        /** A single letter is almost everywhere. */
        const val SHORTEST = 2
    }
}
