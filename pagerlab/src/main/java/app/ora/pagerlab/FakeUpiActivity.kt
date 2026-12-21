package app.ora.pagerlab

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A stand-in UPI app for testing ARC's payment screen on an emulator, where no real UPI app exists.
 * Shows the upi://pay link it was given and answers the way real UPI apps do. Lab only; never shipped.
 */
class FakeUpiActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 160, 48, 48) }
        box.addView(TextView(this).apply { text = "Fake UPI\n\n${intent.data}"; textSize = 16f })
        fun answer(label: String, response: String?) = box.addView(Button(this).apply {
            text = label
            textSize = 20f
            setOnClickListener {
                if (response == null) setResult(RESULT_CANCELED) else setResult(RESULT_OK, Intent().putExtra("response", response))
                finish()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 220))
        answer("SUCCESS", "txnId=LAB1&responseCode=00&Status=SUCCESS&txnRef=LAB1")
        answer("PENDING", "txnId=LAB2&Status=SUBMITTED")
        answer("FAILURE", "txnId=LAB3&responseCode=ZD&Status=FAILURE")
        answer("CANCEL", null)
        setContentView(box)
    }
}
