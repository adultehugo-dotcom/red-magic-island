package com.hugo.redmagicisland.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Ressort de l'île (v1.4.0), partagé par IslandView (SpringAnimation) et les tests JUnit.
 *
 * Paramètres Apple demandés : masse 1,0 ; raideur 320 (réponse 2π/√k ≈ 0,35 s) ; amortissement 28
 * (fraction d'amortissement 0,78) → léger dépassement (~2 %) puis retour, ~0,35–0,5 s.
 * Compatible 120/144 Hz : SpringAnimation est piloté par Choreographer (images de l'écran).
 * La simulation [sample] suit la même équation (masse 1, vitesse initiale 0), ce qui permet de
 * vérifier le dépassement et la durée sans téléphone. [step] sert au moteur de morphing et aux
 * tests de la résistance élastique.
 */
object IslandSpring {
    const val MASS = 1f
    const val STIFFNESS = 320f
    const val DAMPING = 28f
    /** Fraction d'amortissement = damping / (2·√(k·m)) ≈ 0,783. */
    val DAMPING_RATIO: Float = (DAMPING / (2f * sqrt(STIFFNESS * MASS))).toFloat()
    /** Déplacement maximal simulé au-delà de la cible (pour la géométrie : 6 %). */
    const val MAX_OVERSHOOT = 0.06f
    /** Étirement élastique maximal le long de l'axe de morphing (fraction de la taille). */
    const val MAX_STRETCH = 0.045f

    data class Sample(val position: Float, val velocity: Float)

    /** Réponse du ressort (s) : 2π / √(k/m). Doit rester dans 0,35–0,45 s. */
    fun responseSec(): Float = (2.0 * PI / sqrt(STIFFNESS.toDouble() / MASS)).toFloat()

    /** Fraction d'amortissement (0,78–0,85 attendu). */
    fun dampingFraction(): Float = DAMPING_RATIO

    /**
     * Étirement directionnel lié à la vitesse : positif en ouverture, négatif en repli,
     * borné à ±4,5 % pour rester une élasticité discrète (jamais un effet élastique cheap).
     */
    fun stretchFor(velocity: Float): Float = (velocity * 0.028f).coerceIn(-MAX_STRETCH, MAX_STRETCH)

    /** Un pas d'intégration (sous-pas ≤ 1/240 s) : position et vitesse après [dtSec]. */
    fun step(position: Float, velocity: Float, target: Float, dtSec: Float): Sample {
        var p = position
        var v = velocity
        var remaining = dtSec.coerceIn(0f, 0.05f)
        val h = 1f / 240f
        while (remaining > 0f) {
            val dt = minOf(remaining, h)
            val a = -(STIFFNESS * (p - target) + DAMPING * v) / MASS
            v += a * dt
            p += v * dt
            remaining -= dt
        }
        return Sample(p, v)
    }

    private fun sampleRaw(tSec: Float, from: Float, to: Float): Pair<Double, Double> {
        val w0 = sqrt(STIFFNESS.toDouble() / MASS)
        val z = DAMPING_RATIO.toDouble()
        val wd = w0 * sqrt(1.0 - z * z)
        val x0 = (from - to).toDouble()
        val e = exp(-z * w0 * tSec)
        val cosT = cos(wd * tSec)
        val sinT = kotlin.math.sin(wd * tSec)
        val a = x0
        val b = -z * w0 * x0 / wd
        val x = e * (a * cosT + b * sinT)
        val dx = e * ((-z * w0 * a + b * wd) * cosT + (-z * w0 * b - a * wd) * sinT)
        return (to + x) to dx
    }

    /** Position normalisée du ressort à l'instant [tSec] (secondes), de [from] vers [to]. */
    fun sample(tSec: Float, from: Float = 0f, to: Float = 1f): Float = sampleRaw(tSec, from, to).first.toFloat()

    /** Vitesse normalisée (par seconde) à l'instant [tSec]. */
    fun velocityAt(tSec: Float, from: Float = 0f, to: Float = 1f): Float = sampleRaw(tSec, from, to).second.toFloat()

    /** Dépassement maximal (fraction de la course) et instant où il arrive. */
    fun overshootPeak(): Pair<Float, Float> {
        val w0 = sqrt(STIFFNESS.toDouble() / MASS)
        val z = DAMPING_RATIO.toDouble()
        val wd = w0 * sqrt(1.0 - z * z)
        val t = (PI / wd).toFloat()
        return (sample(t) - 1f) to t
    }

    /** Premier instant (s) après lequel la position reste à ±[tolerance] de la cible. */
    fun settlingTimeSec(tolerance: Float = 0.01f, maxSec: Float = 2f): Float {
        var t = 0f
        var lastOut = 0f
        while (t < maxSec) {
            if (abs(sample(t) - 1f) > tolerance) lastOut = t
            t += 0.002f
        }
        return lastOut
    }
}

/**
 * Résistance élastique (rubber-band) quand on glisse au-delà d'une limite : la course réelle
 * s'approche de [limitPx] sans jamais la dépasser, avec une résistance croissante.
 */
fun rubberBand(deltaPx: Float, limitPx: Float): Float {
    if (limitPx <= 0f) return 0f
    val a = abs(deltaPx)
    val r = a * limitPx / (a + limitPx)
    return if (deltaPx < 0f) -r else r
}
