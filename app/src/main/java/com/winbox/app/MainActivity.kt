package com.winbox.app

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

class MainActivity : Activity() {

    private lateinit var status: TextView

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setPadding(48, 96, 48, 48)

        val title = TextView(this)
        title.text = "WinBox"
        title.textSize = 30f

        status = TextView(this)
        status.textSize = 15f
        status.setPadding(0, 32, 0, 32)

        val start = Button(this)
        start.text = "START"
        start.setOnClickListener { sendAction("START") }

        val stop = Button(this)
        stop.text = "STOP"
        stop.setOnClickListener { sendAction("STOP") }

        val check = Button(this)
        check.text = "CHECK QEMU"
        check.setOnClickListener { checkQemu() }

        root.addView(title)
        root.addView(status)
        root.addView(start)
        root.addView(stop)
        root.addView(check)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        val f = IntentFilter(VmService.ACTION_STOPPED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, f)
        }
        refresh()
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
    }

    private fun sendAction(action: String) {
        val i = Intent(this, VmService::class.java)
        i.action = action
        if (action == "START" && Build.VERSION.SDK_INT >= 26) {
            startForegroundService(i)
        } else {
            startService(i)
        }
        status.postDelayed({ refresh() }, 800)
    }

    private fun refresh() {
        val dir = VmService.vmDir(this)
        val bin = File(applicationInfo.nativeLibraryDir, VmService.QEMU_LIB)
        val sb = StringBuilder()
        sb.append(if (VmService.running) "Windows: RUNNING\n\n" else "Windows: stopped\n\n")
        sb.append("QEMU binary: ").append(if (bin.exists()) "found" else "MISSING (next step)").append("\n\n")
        sb.append("Put these files in:\n").append(dir.absolutePath).append("\n")
        for (n in listOf("QEMU_EFI.fd", "vars.fd", "windows.qcow2", "windows.iso")) {
            sb.append(if (File(dir, n).exists()) "  [x] " else "  [ ] ").append(n).append("\n")
        }
        status.text = sb.toString()
    }

    private fun checkQemu() {
        val bin = File(applicationInfo.nativeLibraryDir, VmService.QEMU_LIB)
        if (!bin.exists()) {
            status.text = "QEMU binary not bundled yet. App skeleton works."
            return
        }
        Thread {
            val out = try {
                val p = ProcessBuilder(bin.absolutePath, "--version").redirectErrorStream(true).start()
                val t = p.inputStream.bufferedReader().readText()
                p.waitFor()
                t
            } catch (e: Exception) {
                "Error: " + e.message
            }
            runOnUiThread { status.text = out }
        }.start()
    }
}
