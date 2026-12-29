package com.trevisolli.conselheirosticker.review

import android.app.Activity
import android.content.Context
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await

/**
 * Pede a avaliação da Play Store dentro do app, uma única vez, depois de criar uma figurinha.
 *
 * A Play decide se mostra o cartão (há uma cota por usuário) e não informa se ele apareceu.
 * Qualquer falha é silenciosa: a pessoa segue usando o app normalmente.
 */
object InAppReview {
    private const val PREFS = "in_app_review"
    private const val KEY_ASKED = "asked"

    /** Tempo para a pessoa ver a figurinha no pacote antes do cartão. */
    private const val DELAY_MS = 1200L

    suspend fun askOnce(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED, false)) return
        try {
            val manager = ReviewManagerFactory.create(activity)
            val info = manager.requestReviewFlow().await()
            delay(DELAY_MS)
            if (activity.isFinishing || activity.isDestroyed) return
            manager.launchReviewFlow(activity, info).await()
            // Só marca depois do fluxo: sem internet ou sem Play Store, tenta na próxima figurinha.
            prefs.edit().putBoolean(KEY_ASKED, true).apply()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}
