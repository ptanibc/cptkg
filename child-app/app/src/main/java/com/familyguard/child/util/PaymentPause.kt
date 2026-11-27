package com.familyguard.child.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.familyguard.child.R
import com.familyguard.child.data.Api
import com.familyguard.child.data.Store
import com.familyguard.child.service.EnforcementService
import com.familyguard.child.service.WsChild
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * PAYMENT PAUSE (vc19, opt-in — rules.paymentPause, dashboard Set tab).
 *
 * Paytm / BHIM / ICICI jaise UPI apps payment par kisi BHI third-party
 * accessibility service ko block/warn karte hain (Paytm "Warning 81004:
 * Accessibility settings are enabled"). Wo unki jaayaz security check hai —
 * accessibility UPI PIN churane ka jaana-maana raasta hai. Ye app bina
 * accessibility ke chalti hi nahi, isliye service ON rakh kar warning se
 * bachna possible nahi (aur koshish bhi galat hoga).
 *
 * Jo imaandaar hai wahi hota hai: payment app khulte hi ye service KHUD ko
 * genuinely band kar deti hai — Paytm ko wahi dikhta hai jo sach hai (koi
 * service enabled nahi). Service wapas sirf phone ka user ON kar sakta hai
 * (Settings → Accessibility → Device Health); payment ke baad wahi karna
 * hota hai, notification aa chuki hoti hai. Wapas ON hote hi parent ko
 * "payment_resume" event chala jata hai; GRACE_MS ke andar na ho to
 * SelfHeal ka normal "accessibility_disabled" alarm jalta hai.
 */
object PaymentPause {

    /** Payment/UPI apps — inke khulte hi pause. */
    val PKGS = setOf(
        "net.one97.paytm",                    // Paytm
        "com.phonepe.app",                    // PhonePe
        "com.google.android.apps.nbu.paisa",  // Google Pay
        "in.org.npci.upiapp"                  // BHIM
    )

    /** Itne der tak accessibility OFF rehna "normal payment window" hai — parent
     *  alarm NAHI, full-screen nag NAHI (payment ke beech settings screen na
     *  chadh jaye). Iske baad SelfHeal ka usual tamper-alarm chalta hai. */
    const val GRACE_MS = 10 * 60_000L

    private const val NOTIF_ID = 2008
    private const val CHANNEL = "dh_info"
    private const val REEVENT_MS = 60_000L

    fun active(): Boolean {
        val at = Store.paymentPauseAt
        return at > 0L && System.currentTimeMillis() - at < GRACE_MS
    }

    /** EnforcementService.onAccessibilityEvent se — payment app ka window dikha. */
    fun begin(ctx: Context, pkg: String) {
        val now = System.currentTimeMillis()
        val fresh = now - Store.paymentPauseAt >= REEVENT_MS
        Store.paymentPauseAt = now
        if (fresh) {
            tellParent("payment_pause", pkg)
            nag(ctx)
        }
        // Service genuinely band — Settings.Secure ki enabled list se bhi utar
        // jati hai (AccessibilityService.disableSelf). Wapas ON sirf user kar sakta hai.
        EnforcementService.disableSelfSafe()
    }

    /** Accessibility wapas ON hui (EnforcementService.onServiceConnected). */
    fun resumed(ctx: Context) {
        cancel(ctx)
        val pausedAt = Store.paymentPauseAt
        if (pausedAt <= 0L) return // pause ke bina normal bind — kuch nahi
        Store.paymentPauseAt = 0L
        tellParent("payment_resume", "")
    }

    private fun tellParent(type: String, pkg: String) {
        val data = JsonObject().apply { if (pkg.isNotBlank()) addProperty("pkg", pkg) }
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                if (WsChild.connected.value) {
                    // Server ka "event" shape: type="event" + eventType (GeofenceChecker
                    // jaisa) — direct type="payment_pause" default case me drop ho jata.
                    val m = JsonObject()
                    m.addProperty("type", "event")
                    m.addProperty("eventType", type)
                    m.add("data", data)
                    m.addProperty("t", System.currentTimeMillis())
                    // WS se gaya nahi (send false) to REST fallback — event miss na ho
                    if (!(WsChild.connected.value && WsChild.send(m.toString()))) {
                        Api.postEvent(type, data)
                    }
                } else {
                    Api.postEvent(type, data)
                }
            }
        }
    }

    /** Shade me quiet reminder — NO heads-up/full-screen: payment app ke upar na chadhe. */
    private fun nag(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Device Health", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val text = "Turn Device Health back on after the payment: Settings \u2192 Accessibility \u2192 Device Health."
            val pi = PendingIntent.getActivity(
                ctx, NOTIF_ID, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle("Device Health paused for the payment")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n)
        }
    }

    private fun cancel(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIF_ID) }
    }
}
