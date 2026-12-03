package `in`.impactconnect.galpu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsManager

/** Runs only when the owner turned the SMS helper on. Replies to a text that begins with GALPU. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!SmsAuto.enabled(ctx)) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        val sender = msgs[0].originatingAddress ?: return
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        if (body.trim().startsWith("Galpu:")) return // never answer our own style of message
        val pending = goAsync()
        Thread {
            try {
                val d = SmsAuto.decide(ctx, sender, body)
                val reply = d.reply
                if (reply != null) {
                    val sm = ctx.getSystemService(SmsManager::class.java)
                    val parts = sm.divideMessage(reply)
                    if (parts.size > 1) sm.sendMultipartTextMessage(sender, null, parts, null, null)
                    else sm.sendTextMessage(sender, null, reply, null, null)
                }
            } catch (e: Throwable) {
                SmsAuto.addLog(ctx, sender, "error: " + (e.message ?: "send failed"))
            } finally { pending.finish() }
        }.start()
    }
}
