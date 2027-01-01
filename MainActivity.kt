package com.smartlinkwifi.sltv

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.util.concurrent.Executors

data class Channel(val id: String, val name: String, val categoryId: String, val logo: String?, val url: String)

class MainActivity : Activity() {
    private val blue = Color.rgb(0, 119, 255)
    private val navy = Color.rgb(4, 15, 39)
    private val panel = Color.rgb(8, 27, 63)
    private val orange = Color.rgb(255, 164, 36)
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var controls: View? = null
    private var channelList: LinearLayout? = null
    private var channels = mutableListOf<Channel>()
    private var currentIndex = 0
    private var host = "http://172.21.22.23:8080"
    private var username = "7654321"
    private var password = "1234567"
    private var fullscreen = false
    private val hideControls = Runnable { controls?.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        val prefs = getSharedPreferences("slwtv", Context.MODE_PRIVATE)
        host = prefs.getString("host", host) ?: host
        username = prefs.getString("user", username) ?: username
        password = prefs.getString("pass", password) ?: password
        showLogin()
    }

    private fun text(value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL }

    private fun field(value: String, hint: String, secret: Boolean = false): EditText =
        EditText(this).apply {
            setText(value); this.hint = hint; textSize = 16f; setTextColor(Color.WHITE); setHintTextColor(0xff8d9bb5.toInt())
            setSingleLine(true); setPadding(18, 8, 18, 8); setBackgroundColor(0xff101d38.toInt())
            if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

    private fun button(label: String, action: () -> Unit): Button =
        Button(this).apply { text = label; isAllCaps = false; textSize = 15f; setTextColor(Color.WHITE); setBackgroundColor(blue); setOnClickListener { action() } }

    private fun showLogin(message: String = "") {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 20, 32, 20); setBackgroundColor(navy) }
        root.addView(text("SLW-TV  |  SMART LINK WIFI TV", 25f, Color.WHITE, true))
        root.addView(text("IPTV সার্ভার তথ্য দিন", 15f, 0xffa9c7ec.toInt()))
        val h = field(host, "Server URL / Address")
        val u = field(username, "Username")
        val p = field(password, "Password", true)
        listOf(h,u,p).forEach { root.addView(it, LinearLayout.LayoutParams(-1, 54).apply { topMargin = 12 }) }
        root.addView(button("CONNECT & LOAD CHANNELS", {
            host = h.text.toString().trim().trimEnd('/')
            username = u.text.toString().trim()
            password = p.text.toString()
            getSharedPreferences("slwtv", 0).edit().putString("host",host).putString("user",username).putString("pass",password).apply()
            loadChannels()
        }), LinearLayout.LayoutParams(-1, 58).apply { topMargin = 18 })
        if (message.isNotBlank()) root.addView(text(message, 14f, 0xffffb15a.toInt()))
        root.addView(text("সার্ভারটি আপনার TV/Box-এর নেটওয়ার্ক থেকে reachable হতে হবে।", 13f, 0xff9aabc5.toInt()))
        setContentView(root)
    }

    private fun loadChannels() {
        showLogin("চ্যানেল লোড হচ্ছে…")
        worker.execute {
            try {
                val encodedU = URLEncoder.encode(username, "UTF-8")
                val encodedP = URLEncoder.encode(password, "UTF-8")
                val api = "$host/player_api.php?username=$encodedU&password=$encodedP&action=get_live_streams"
                val conn = URL(api).openConnection() as HttpURLConnection
                conn.connectTimeout = 12000; conn.readTimeout = 20000
                conn.setRequestProperty("User-Agent", "SLW-TV/1.0")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val arr = JSONArray(body)
                val found = mutableListOf<Channel>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("stream_id")
                    val name = o.optString("name", "Channel $id")
                    val ext = o.optString("container_extension", "ts").ifBlank { "ts" }
                    val stream = "$host/live/$encodedU/$encodedP/$id.$ext"
                    found.add(Channel(id, name, o.optString("category_id"), o.optString("stream_icon").takeIf { it.isNotBlank() }, stream))
                }
                handler.post {
                    if (found.isEmpty()) showLogin("কোনো Live TV channel পাওয়া যায়নি। API/username/password পরীক্ষা করুন।")
                    else { channels = found; showTV() ; play(0) }
                }
            } catch (e: Exception) {
                handler.post { showLogin("সংযোগ ব্যর্থ: ${e.message ?: "Server/API error"}") }
            }
        }
    }

    private fun showTV() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(navy) }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(18,8,18,8); setBackgroundColor(0xff061a43.toInt()); gravity = Gravity.CENTER_VERTICAL }
        header.addView(text("SLW-TV", 24f, Color.WHITE, true), LinearLayout.LayoutParams(0,54,1f))
        header.addView(button("↻ Refresh", { loadChannels() }))
        root.addView(header)
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val listScroll = ScrollView(this).apply { setBackgroundColor(0xff06112a.toInt()) }
        channelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(6,6,6,6) }
        listScroll.addView(channelList)
        val listParams = LinearLayout.LayoutParams(280, -1)
        body.addView(listScroll, listParams)
        val right = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView = PlayerView(this).apply { useController = true; controllerShowTimeoutMs = 3000; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING) }
        right.addView(playerView, FrameLayout.LayoutParams(-1,-1))
        controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(8,8,8,8); setBackgroundColor(0xdd061a43.toInt()) }
        controls!!.addView(button("CH−", { play(currentIndex-1) }))
        controls!!.addView(button("CH+", { play(currentIndex+1) }))
        controls!!.addView(button("CHANNEL LIST", { listScroll.visibility = if (listScroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE }))
        controls!!.addView(button("FULL SCREEN", { listScroll.visibility = View.GONE; fullscreen = true }))
        val controlParams = FrameLayout.LayoutParams(-1, 58, Gravity.BOTTOM)
        right.addView(controls, controlParams)
        body.addView(right, LinearLayout.LayoutParams(0,-1,1f))
        root.addView(body, LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        channels.forEachIndexed { index, ch ->
            val b = TextView(this).apply {
                text = "%03d  %s".format(index+1, ch.name)
                textSize = 15f; setTextColor(Color.WHITE); setPadding(12,14,8,14); isFocusable = true; isFocusableInTouchMode = true
                setBackgroundColor(if (index == currentIndex) 0xff075fc9.toInt() else panel)
                setOnClickListener { play(index) }
            }
            channelList?.addView(b, LinearLayout.LayoutParams(-1, 52).apply { bottomMargin = 3 })
        }
        channelList?.getChildAt(0)?.requestFocus()
        player = ExoPlayer.Builder(this).build().also { playerView?.player = it }
    }

    private fun play(index: Int) {
        if (channels.isEmpty()) return
        currentIndex = (index + channels.size) % channels.size
        val ch = channels[currentIndex]
        val item = MediaItem.fromUri(ch.url)
        player?.setMediaItem(item); player?.prepare(); player?.playWhenReady = true
        channelList?.let { list ->
            for (i in 0 until list.childCount) {
                (list.getChildAt(i) as? TextView)?.setBackgroundColor(if (i == currentIndex) 0xff075fc9.toInt() else panel)
            }
        }
        controls?.visibility = View.VISIBLE
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, 3000)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> { if (channels.isNotEmpty()) { play(currentIndex+1); return true } }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> { if (channels.isNotEmpty()) { play(currentIndex-1); return true } }
            KeyEvent.KEYCODE_MENU -> { controls?.visibility = View.VISIBLE; handler.removeCallbacks(hideControls); handler.postDelayed(hideControls,3000); return true }
            KeyEvent.KEYCODE_BACK -> { if (fullscreen) { fullscreen = false; return true } }
        }
        controls?.visibility = View.VISIBLE
        handler.removeCallbacks(hideControls); handler.postDelayed(hideControls,3000)
        return super.onKeyDown(keyCode,event)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.release(); player = null
        worker.shutdownNow()
        super.onDestroy()
    }
}
