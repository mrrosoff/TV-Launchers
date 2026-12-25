package dev.mrrosoff.tv.dot.data

import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.dots.ParticleView
import java.util.Calendar

/** A themed day: its greeting, colours, an emblem beside the greeting, and an ambient effect. */
class Occasion(
    val id: String,
    val greeting: String,
    /** The emblem and greeting colour. */
    val accent: Int,
    /** A second colour for the corner glow and the effect. */
    val secondary: Int,
    /** A Lucide icon. */
    val emblem: Int,
    val effect: ParticleView.Effect,
)

object Occasions {

    private const val ORANGE = 0xFFFF7A18.toInt()
    private const val PURPLE = 0xFF8A4DFF.toInt()
    private const val ICE = 0xFF9FD8FF.toInt()
    private const val BLUE = 0xFF3D6BFF.toInt()
    private const val RED = 0xFFFF3B3B.toInt()
    private const val GOLD = 0xFFFFC83D.toInt()
    private const val PINK = 0xFFFF5FA2.toInt()
    private const val CRANBERRY = 0xFFFF5A52.toInt()
    private const val PINE = 0xFF2FBF71.toInt()

    const val NEW_YEARS_EVE = "newyearseve"

    /** Ids accepted by [preview]; "" follows the calendar. */
    val previewIds = listOf("", "halloween", "holidays", "christmas", "newyearseve", "newyear", "valentines", "july4", "thanksgiving", "birthday")

    /**
     * The occasion for [day], or null on an ordinary day. Birthdays come first; [birthdays] is
     * "Name:MM-DD" pairs separated by commas, from the gitignored personal.properties.
     */
    fun on(day: Calendar, birthdays: String): Occasion? {
        val month = day.get(Calendar.MONTH) + 1
        val date = day.get(Calendar.DAY_OF_MONTH)
        birthday(month, date, birthdays)?.let { return it }
        return when {
            month == 10 && date in 24..31 -> halloween()
            month == 12 && date == 25 -> christmas()
            month == 12 && date in 18..30 -> holidays()
            month == 12 && date == 31 -> newYearsEve()
            month == 1 && date == 1 -> newYear()
            month == 2 && date == 14 -> valentines()
            month == 7 && date == 4 -> july4()
            // The fourth Thursday of November.
            month == 11 && date in 22..28 && day.get(Calendar.DAY_OF_WEEK) == Calendar.THURSDAY -> thanksgiving()
            else -> null
        }
    }

    /** A theme by id, to see it outside its dates. */
    fun preview(id: String, birthdays: String): Occasion? = when (id) {
        "halloween" -> halloween()
        "holidays" -> holidays()
        "christmas" -> christmas()
        "newyearseve" -> newYearsEve()
        "newyear" -> newYear()
        "valentines" -> valentines()
        "july4" -> july4()
        "thanksgiving" -> thanksgiving()
        "birthday" -> birthdayFor(parse(birthdays).firstOrNull()?.first ?: "you")
        else -> null
    }

    private fun birthday(month: Int, date: Int, birthdays: String): Occasion? =
        parse(birthdays).firstOrNull { it.second == month && it.third == date }?.let { birthdayFor(it.first) }

    private fun parse(birthdays: String): List<Triple<String, Int, Int>> = birthdays.split(',').mapNotNull { entry ->
        val name = entry.substringBefore(':').trim()
        val md = entry.substringAfter(':', "").trim().split('-')
        val m = md.getOrNull(0)?.toIntOrNull()
        val d = md.getOrNull(1)?.toIntOrNull()
        if (name.isEmpty() || m == null || d == null) null else Triple(name, m, d)
    }

    private fun halloween() = Occasion("halloween", "Happy Halloween", ORANGE, PURPLE, R.drawable.ic_ghost, ParticleView.Effect.BATS)
    private fun holidays() = Occasion("holidays", "Happy holidays", ICE, BLUE, R.drawable.ic_snowflake, ParticleView.Effect.SNOW)
    private fun christmas() = Occasion("christmas", "Merry Christmas", CRANBERRY, PINE, R.drawable.ic_tree, ParticleView.Effect.SNOW)
    /** Home counts down to midnight in place of this greeting; see [dev.mrrosoff.tv.dot.home.Countdown]. */
    private fun newYearsEve() = Occasion(NEW_YEARS_EVE, "New Year's Eve", GOLD, ICE, R.drawable.ic_sparkles, ParticleView.Effect.SNOW)
    fun newYear() = Occasion("newyear", "Happy new year", GOLD, ICE, R.drawable.ic_sparkles, ParticleView.Effect.FIREWORKS)
    private fun valentines() = Occasion("valentines", "Happy Valentine's Day", PINK, RED, R.drawable.ic_heart, ParticleView.Effect.HEARTS)
    private fun thanksgiving() = Occasion("thanksgiving", "Happy Thanksgiving", GOLD, ORANGE, R.drawable.ic_wheat, ParticleView.Effect.CONFETTI)
    private fun july4() = Occasion("july4", "Happy 4th of July", RED, BLUE, R.drawable.ic_star, ParticleView.Effect.FIREWORKS)
    private fun birthdayFor(name: String) = Occasion("birthday", "Happy birthday $name", GOLD, PINK, R.drawable.ic_cake, ParticleView.Effect.CONFETTI)
}
