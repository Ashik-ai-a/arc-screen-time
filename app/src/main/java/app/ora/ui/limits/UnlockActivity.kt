package app.ora.ui.limits

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.ora.OraApp
import app.ora.core.Liquid
import app.ora.core.UpiOutcome
import app.ora.data.ThemeMode
import app.ora.data.Unlock
import app.ora.tracking.LiveSessionService
import app.ora.ui.Note
import app.ora.ui.PrimaryButton
import app.ora.ui.SecondaryButton
import app.ora.ui.theme.Ora
import app.ora.ui.theme.OraTheme
import app.ora.ui.theme.Type
import kotlinx.coroutines.launch

/**
 * Pays for more time on an app whose limit is spent. It hands the amount to the phone's UPI app, addressed
 * to the UPI ID the user chose in ARC, and waits for that app's answer. ARC never sees or holds the money
 * and has no internet access; the payment is entirely between the user's UPI app and their bank.
 *
 * The answer is the UPI app's word, not a bank receipt — enough for a promise the user makes to themselves.
 */
class UnlockActivity : ComponentActivity() {

    private enum class Stage { PAYING, PENDING, FAILED, CANCELLED, NO_APP }

    private val graph get() = (application as OraApp).graph
    private var stage by mutableStateOf(Stage.PAYING)

    private val pkg get() = intent.getStringExtra(PKG).orEmpty()
    private val minutes get() = intent.getIntExtra(MINUTES, 10)
    private val rupees get() = intent.getIntExtra(RUPEES, 0)

    private val pay = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val response = data?.getStringExtra("response") ?: data?.getStringExtra("Status")?.let { "Status=$it" }
        stage = when (Liquid.upiOutcome(response)) {
            UpiOutcome.PAID -> { grant(); Stage.PAYING }
            UpiOutcome.PENDING -> Stage.PENDING
            UpiOutcome.CANCELLED -> Stage.CANCELLED
            UpiOutcome.FAILED -> Stage.FAILED
        }
    }

    /**
     * A second tap on the wall while a payment is open must not start a second payment. Once the first has
     * ended, a new request (another app's wall, say) replaces it.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (stage == Stage.PAYING) return
        setIntent(intent)
        if (pkg.isEmpty() || rupees <= 0) return
        stage = Stage.PAYING
        openUpi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (pkg.isEmpty() || rupees <= 0) {
            finish()
            return
        }
        if (savedInstanceState == null) openUpi()
        setContent {
            OraTheme(ThemeMode.SYSTEM) {
                Column(
                    Modifier.fillMaxSize().background(Ora.colors.bg).safeDrawingPadding().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    val app = graph.apps.label(pkg)
                    when (stage) {
                        Stage.PAYING -> {
                            Text("₹$rupees for $minutes more minutes of $app", style = Type.title, color = Ora.colors.ink)
                            Spacer(Modifier.height(10.dp))
                            Note("Finish the payment in your UPI app. ARC unlocks $app as soon as it says the payment went through.")
                        }
                        Stage.PENDING -> {
                            Text("Your bank is still working on it", style = Type.title, color = Ora.colors.ink)
                            Spacer(Modifier.height(10.dp))
                            Note(
                                "Your UPI app says the ₹$rupees payment is pending. Most finish within a few minutes; if it fails, the bank " +
                                    "returns the money by itself. Your UPI app's history shows how it ended.",
                            )
                            Spacer(Modifier.height(24.dp))
                            PrimaryButton("Unlock $minutes minutes now", { grant() }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            SecondaryButton("Not now", { finish() }, Modifier.fillMaxWidth())
                        }
                        Stage.CANCELLED -> {
                            Text("Payment cancelled", style = Type.title, color = Ora.colors.ink)
                            Spacer(Modifier.height(10.dp))
                            Note("No money moved and nothing was unlocked. Maybe that's the answer to “is it worth it?”.")
                            Spacer(Modifier.height(24.dp))
                            PrimaryButton("Pay ₹$rupees", { stage = Stage.PAYING; openUpi() }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            SecondaryButton("Leave it", { finish() }, Modifier.fillMaxWidth())
                        }
                        Stage.FAILED -> {
                            Text("The payment didn't go through", style = Type.title, color = Ora.colors.ink)
                            Spacer(Modifier.height(10.dp))
                            Note(
                                "Nothing was unlocked. A failed UPI payment isn't charged; if your bank did take it, it comes back by itself. Check the UPI ID in ARC → Profile → Limits. " +
                                    "Two common causes: paying a UPI ID on the same bank account you pay from, and UPI apps that block payment links " +
                                    "to personal IDs. A different account, or a shop's or charity's UPI ID, works everywhere.",
                            )
                            Spacer(Modifier.height(24.dp))
                            PrimaryButton("Try again", { stage = Stage.PAYING; openUpi() }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            SecondaryButton("Not now", { finish() }, Modifier.fillMaxWidth())
                        }
                        Stage.NO_APP -> {
                            Text("No UPI app on this phone", style = Type.title, color = Ora.colors.ink)
                            Spacer(Modifier.height(10.dp))
                            Note("Paying for extra time needs a UPI app such as Google Pay, PhonePe or Paytm. You can also set the price to ₹0 in ARC → Profile → Limits.")
                            Spacer(Modifier.height(24.dp))
                            SecondaryButton("Close", { finish() }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

    private fun openUpi() = lifecycleScope.launch {
        val s = graph.settings.now()
        val uri = Uri.Builder().scheme("upi").authority("pay")
            .appendQueryParameter("pa", s.payTo.trim())
            .appendQueryParameter("pn", s.payName.trim().ifEmpty { "ARC limit" })
            .appendQueryParameter("am", "$rupees.00")
            .appendQueryParameter("cu", "INR")
            .appendQueryParameter("tn", "ARC: $minutes more minutes")
            .build()
        val view = Intent(Intent.ACTION_VIEW, uri)
        if (!s.canPay || view.resolveActivity(packageManager) == null) {
            stage = Stage.NO_APP
            return@launch
        }
        runCatching { pay.launch(Intent.createChooser(view, "Pay with")) }.onFailure { stage = Stage.NO_APP }
    }

    private var granted = false

    private fun grant() = lifecycleScope.launch {
        if (granted) return@launch
        granted = true
        graph.db.unlocks().add(Unlock(packageName = pkg, at = System.currentTimeMillis(), minutes = minutes, rupees = rupees))
        LiveSessionService.start(this@UnlockActivity) // wakes it, so the wall is gone before the app is back in front
        finish()
    }

    companion object {
        private const val PKG = "pkg"
        private const val MINUTES = "minutes"
        private const val RUPEES = "rupees"

        fun intent(context: Context, pkg: String, minutes: Int, rupees: Int): Intent =
            Intent(context, UnlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(PKG, pkg).putExtra(MINUTES, minutes).putExtra(RUPEES, rupees)
    }
}
