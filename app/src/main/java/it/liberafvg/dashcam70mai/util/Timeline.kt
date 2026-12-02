package it.liberafvg.dashcam70mai.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Un giorno della Timeline con le sue riprese, le più recenti in alto. */
data class DaySection(
    val date: LocalDate,
    val label: String,
    val clips: List<Recording>
) {
    val hasEvents: Boolean get() = clips.any { it.isEvent }
}

/**
 * Timeline: unisce le registrazioni di tutte le cartelle, le ordina nel
 * tempo e le raggruppa per giorno. Le riprese senza data nel nome finiscono
 * in una sezione "Senza data" in fondo.
 */
object Timeline {

    private val DAY_LABEL = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALY)

    /** Deduplica per (categoria, chiave) e costruisce le sezioni per giorno. */
    fun build(all: List<Recording>): List<DaySection> {
        val deduped = all.distinctBy { it.category to it.key }
        val withDate = deduped.filter { it.dateTime != null }
        val withoutDate = deduped.filter { it.dateTime == null }

        val byDay = withDate.groupBy { it.dateTime!!.toLocalDate() }
        val sections = byDay.entries
            .sortedByDescending { it.key }
            .map { (day, clips) ->
                DaySection(
                    date = day,
                    label = day.format(DAY_LABEL).replaceFirstChar { it.uppercase() },
                    clips = clips.sortedByDescending { it.dateTime ?: LocalDateTime.MIN }
                )
            }
            .toMutableList()

        if (withoutDate.isNotEmpty()) {
            sections.add(
                DaySection(
                    date = LocalDate.MIN,
                    label = "Senza data",
                    clips = withoutDate.sortedBy { it.key }
                )
            )
        }
        return sections
    }
}
