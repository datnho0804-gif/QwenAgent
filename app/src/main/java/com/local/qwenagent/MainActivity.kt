package com.local.qwenagent

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val bridgeBase = "http://127.0.0.1:8082"
    private val agentToken = "qwen-local-agent"
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var tvStatus: TextView
    private lateinit var scrollChat: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var cmdBar: LinearLayout
    private lateinit var tvPendingCmd: TextView
    private lateinit var btnRunCmd: Button
    private lateinit var btnSkipCmd: Button
    private lateinit var etPrompt: EditText
    private lateinit var btnSend: Button

    private var pendingCmd: String = ""
    private var isBusy: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        scrollChat = findViewById(R.id.scrollChat)
        chatContainer = findViewById(R.id.chatContainer)
        cmdBar = findViewById(R.id.cmdBar)
        tvPendingCmd = findViewById(R.id.tvPendingCmd)
        btnRunCmd = findViewById(R.id.btnRunCmd)
        btnSkipCmd = findViewById(R.id.btnSkipCmd)
        etPrompt = findViewById(R.id.etPrompt)
        btnSend = findViewById(R.id.btnSend)

        findViewById<Button>(R.id.btnPing).setOnClickListener { checkHealth() }
        findViewById<Button>(R.id.btnClear).setOnClickListener { clearChat() }
        btnSend.setOnClickListener { sendPrompt() }
        btnRunCmd.setOnClickListener { executePendingCmd() }
        btnSkipCmd.setOnClickListener {
            pendingCmd = ""
            cmdBar.visibility = View.GONE
            addBubble("He thong: Da bo qua lenh de xuat.", "#1C1917", "#FBBF24")
        }

        checkHealth()
    }

    private fun setBusy(busy: Boolean) {
        isBusy = busy
        runOnUiThread {
            btnSend.isEnabled = !busy
            btnRunCmd.isEnabled = !busy
            btnSkipCmd.isEnabled = !busy
        }
    }

    private fun addBubble(text: String, bgHex: String, textHex: String): TextView {
        val tv = TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(textHex))
            setBackgroundColor(Color.parseColor(bgHex))
            setPadding(24, 18, 24, 18)
            textSize = 14f
            setTextIsSelectable(true)
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = 16
            layoutParams = params
        }
        chatContainer.addView(tv)
        scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun requestJson(method: String, path: String, body: JSONObject? = null): JSONObject {
        val conn = (URL("$bridgeBase$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 180000
            setRequestProperty("X-Agent-Token", agentToken)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                OutputStreamWriter(outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            }
        }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()
        return JSONObject(text)
    }

    private fun checkHealth() {
        tvStatus.text = "Dang kiem tra Termux (8081 & 8082)..."
        tvStatus.setTextColor(Color.parseColor("#FBBF24"))
        executor.execute {
            try {
                val res = requestJson("GET", "/health")
                val llmReady = res.optBoolean("llm_ready", false)
                runOnUiThread {
                    if (llmReady) {
                        tvStatus.text = "Da ket noi: Qwen3.5-4B + Termux Bridge"
                        tvStatus.setTextColor(Color.parseColor("#10B981"))
                    } else {
                        tvStatus.text = "Bridge OK nhung Qwen3.5 (8081) chua san sang"
                        tvStatus.setTextColor(Color.parseColor("#F59E0B"))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStatus.text = "Chua bat Termux! Hay go lenh: aiagent"
                    tvStatus.setTextColor(Color.parseColor("#EF4444"))
                }
            }
        }
    }

    private fun sendPrompt() {
        val text = etPrompt.text.toString().trim()
        if (text.isEmpty() || isBusy) return
        etPrompt.setText("")
        cmdBar.visibility = View.GONE
        pendingCmd = ""

        addBubble("Ban:\n$text", "#1E293B", "#93C5FD")
        val waitBubble = addBubble("Agent dang xu ly...", "#161B22", "#9CA3AF")
        setBusy(true)

        executor.execute {
            try {
                val payload = JSONObject().put("prompt", text)
                val res = requestJson("POST", "/chat", payload)
                val reply = res.optString("reply", res.optString("error", "Khong co phan hoi"))
                val cmd = res.optString("pending_cmd", "")
                runOnUiThread {
                    waitBubble.text = "Agent:\n$reply"
                    waitBubble.setTextColor(Color.parseColor("#E6EDF3"))
                    if (cmd.isNotEmpty()) {
                        pendingCmd = cmd
                        tvPendingCmd.text = "$ $cmd"
                        cmdBar.visibility = View.VISIBLE
                    }
                    scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    waitBubble.text = "Loi ket noi Bridge (8082): ${e.message}\nHay kiem tra Termux da chay `aiagent` chua."
                    waitBubble.setTextColor(Color.parseColor("#FCA5A5"))
                }
            } finally {
                setBusy(false)
            }
        }
    }

    private fun executePendingCmd() {
        val cmd = pendingCmd
        if (cmd.isEmpty() || isBusy) return
        pendingCmd = ""
        cmdBar.visibility = View.GONE

        addBubble("$ $cmd", "#1C1917", "#FDE68A")
        val waitBubble = addBubble("Dang chay lenh tren Termux...", "#161B22", "#9CA3AF")
        setBusy(true)

        executor.execute {
            try {
                val payload = JSONObject().put("cmd", cmd)
                val res = requestJson("POST", "/exec", payload)
                val output = res.optString("output", "")
                val summary = res.optString("summary", res.optString("error", ""))
                runOnUiThread {
                    waitBubble.text = "[KET QUA TERMUX]\n$output\n\n[AGENT PHAN TICH]\n$summary"
                    waitBubble.setTextColor(Color.parseColor("#D1FAE5"))
                    scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    waitBubble.text = "Loi thuc thi lenh: ${e.message}"
                    waitBubble.setTextColor(Color.parseColor("#FCA5A5"))
                }
            } finally {
                setBusy(false)
            }
        }
    }

    private fun clearChat() {
        chatContainer.removeAllViews()
        cmdBar.visibility = View.GONE
        pendingCmd = ""
        executor.execute {
            try {
                requestJson("POST", "/clear", JSONObject())
            } catch (_: Exception) {
            }
        }
        addBubble("Da xoa lich su hoi thoai.", "#1C1917", "#FBBF24")
    }
}
