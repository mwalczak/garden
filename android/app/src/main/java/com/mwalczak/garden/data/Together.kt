package com.mwalczak.garden.data

import kotlin.math.hypot

/** Plants close to one another, with the point in the middle of them. */
data class Together(val x: Double, val y: Double, val plants: List<Plant>)

/** Joins plants less than `apart` metres from one another, until no groups are so close. */
fun together(plants: List<Plant>, apart: Double): List<Together> {
    var groups = plants.map { Together(it.x, it.y, listOf(it)) }
    while (true) {
        val joined = ArrayList<Together>()
        for (one in groups) {
            val near = joined.indices.filter { hypot(joined[it].x - one.x, joined[it].y - one.y) < apart }.minByOrNull { hypot(joined[it].x - one.x, joined[it].y - one.y) }
            if (near == null) joined += one
            else {
                val all = joined[near].plants + one.plants
                joined[near] = Together(all.sumOf { it.x } / all.size, all.sumOf { it.y } / all.size, all)
            }
        }
        if (joined.size == groups.size) return joined
        groups = joined
    }
}
