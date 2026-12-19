package com.moussaei.gestion.rappel

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.moussaei.gestion.MainActivity
import com.moussaei.gestion.MoussaApp
import com.moussaei.gestion.R
import com.moussaei.gestion.core.HistoriqueMaps
import com.moussaei.gestion.ui.Ecran
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Rappel du vendredi à 17h : exporter l'historique Google Maps de la semaine et l'importer ici. */
object RappelMaps {

    private const val TRAVAIL = "rappel_maps_vendredi"
    private const val PREFS = "reglages"
    private const val CLE_ACTIF = "rappel_maps_actif"
    private const val ID = 17

    /** Actif par défaut ; sans l'autorisation des notifications, rien ne s'affiche. */
    fun estActif(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CLE_ACTIF, true)

    fun autorise(ctx: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun activer(ctx: Context, actif: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CLE_ACTIF, actif).apply()
        if (actif) programmer(ctx, ExistingWorkPolicy.REPLACE) else WorkManager.getInstance(ctx).cancelUniqueWork(TRAVAIL)
    }

    /** Au démarrage : ne touche pas à un rappel déjà programmé (il peut être sur le point de sonner). */
    fun programmerSiActif(ctx: Context) {
        if (estActif(ctx)) programmer(ctx, ExistingWorkPolicy.KEEP)
    }

    fun programmer(ctx: Context, regle: ExistingWorkPolicy) {
        val maintenant = LocalDateTime.now()
        val delai = Duration.between(maintenant, HistoriqueMaps.prochainRappel(maintenant)).toMillis().coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<RappelMapsWorker>().setInitialDelay(delai, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(TRAVAIL, regle, req)
    }

    fun notifier(ctx: Context) {
        if (!autorise(ctx) || HistoriqueMaps.aJour(MoussaApp.instance.repo.donnees, LocalDate.now())) return
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(Rappel.EXTRA_ONGLET, Ecran.MES_TRAJETS.name)
        }
        val pi = PendingIntent.getActivity(ctx, ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val texte = "Exporte ton historique Google Maps, puis importe-le : tes trajets et tes heures se remplissent."
        val notif = NotificationCompat.Builder(ctx, Rappel.CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("📍 Fin de semaine : importe tes trajets")
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(ID, notif)
    }
}

class RappelMapsWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        if (RappelMaps.estActif(applicationContext)) {
            try { RappelMaps.notifier(applicationContext) } catch (e: Throwable) { /* permission retirée ou appli pas prête */ }
            RappelMaps.programmer(applicationContext, ExistingWorkPolicy.REPLACE) // vendredi prochain
        }
        return Result.success()
    }
}
