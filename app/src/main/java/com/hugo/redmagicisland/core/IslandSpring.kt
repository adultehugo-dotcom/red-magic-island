package com.hugo.redmagicisland.core

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Ressort de l'île (v1.3.0), partagé par IslandView (SpringAnimation) et les tests JUnit.
 *
 * Un seul ressort pilote toute la géométrie (largeur, hauteur, rayon, position verticale) :
 * - raideur 170, amortissement 0,78 → léger dépassement (~2 %) puis retour, ~0,42–0,5 s ;
 * - compatible 120/144 Hz : SpringAnimation est piloté par Choreographer (images de l'écran).
 * La simulation [sample] suit la même équation que SpringForce (masse 1, vitesse initiale 0),
 * ce qui permet de vérifier le dépassement et la durée sans téléphone.
 */
object IslandSpring {
    const val STIFFNESS = 170f
    const val DAMPING_RATIO = 0.78f
    /** Déplacement maximal simulé au-delà de la cible (pour la géométrie : 6 %). */
    const val MAX_OVERSHOOT = 0.06f

    /** Position normalisée du ressort à l'instant [tSec] (secondes), de [from] vers [to]. */
    fun sample(tSec: Float, from: Float = 0f, to: Float = 1f): Float {
        val w0 = sqrt(STIFFNESS.toDouble())
        val z = DAMPING_RATIO.toDouble()
        val wd = w0 * sqrt(1.0 - z * z)
        val x0 = (from - to).toDouble()
        val e = exp(-z * w0 * tSec)
        val x = e * (x0 * cos(wd * tSec) + (-z * w0 * x0 / wd) * kotlin.math.sin(wd * tSec))
        return (to + x).toFloat()
    }

    /** Dépassement maximal (fraction de la course) et instant où il arrive. */
    fun overshootPeak(): Pair<Float, Float> {
        val w0 = sqrt(STIFFNESS.toDouble())
        val z = DAMPING_RATIO.toDouble()
        val wd = w0 * sqrt(1.0 - z * z)
        val t = Math.PI.toFloat() / wd.toFloat()
        return (sample(t) - 1f) to t
    }

    /** Premier instant (s) après lequel la position reste à ±[tolerance] de la cible. */
    fun settlingTimeSec(tolerance: Float = 0.01f, maxSec: Float = 2f): Float {
        var t = 0f
        var lastOut = 0f
        while (t < maxSec) {
            if (kotlin.math.abs(sample(t) - 1f) > tolerance) lastOut = t
            t += 0.002f
        }
        return lastOut
    }
}
