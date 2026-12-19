package com.winbox.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.IBinder
import android.os.PowerManager
import java.io.File

class VmService : Service() {

    companion object {
        const val ACTION_STOPPED = "com.winbox.app.VM_STOPPED"
        const val QEMU_LIB = "libqemu-system-aarch64.so"
        private const val CHANNEL = "winbox_vm"

        @Volatile
        var running = false

        fun vmDir(ctx: Context): File {
            val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
            val d = File(base, "vm")
            d.mkdirs()
            return d
        }
    }

    private var process: Process? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            if (process == null) {
                stopSelf()
            } else {
                stopVm()
            }
            return START_NOT_STICKY
        }
        startForegroundNotification()
        if (process == null) startVm()
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "WinBox", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("WinBox")
            .setContentText("Windows is running")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
        startForeground(1, n)
    }

    private fun kvmAvailable(): Boolean {
        val f = File("/dev/kvm")
        return f.exists() && f.canRead() && f.canWrite()
    }

    private fun buildCommand(bin: String, dir: File): List<String> {
        val accel = if (kvmAvailable())
            listOf("-accel", "kvm", "-cpu", "host")
        else
            listOf("-accel", "tcg,thread=multi,tb-size=256", "-cpu", "max")

        val cmd = ArrayList<String>()
        cmd.add(bin)
        cmd.addAll(listOf("-machine", "virt,gic-version=3"))
        cmd.addAll(accel)
        cmd.addAll(listOf("-smp", "2", "-m", "3072"))
        cmd.addAll(listOf("-drive", "if=pflash,format=raw,readonly=on,file=${dir}/QEMU_EFI.fd"))
        cmd.addAll(listOf("-drive", "if=pflash,format=raw,file=${dir}/vars.fd"))
        cmd.addAll(listOf("-device", "ramfb"))
        cmd.addAll(listOf("-device", "qemu-xhci", "-device", "usb-kbd", "-device", "usb-tablet"))
        cmd.addAll(listOf("-device", "virtio-blk-pci,drive=hd0"))
        cmd.addAll(listOf("-drive", "if=none,id=hd0,file=${dir}/windows.qcow2,format=qcow2,cache=writeback,discard=unmap"))
        if (File(dir, "windows.iso").exists()) {
            cmd.addAll(listOf("-device", "usb-storage,drive=cd0,bootindex=0"))
            cmd.addAll(listOf("-drive", "if=none,id=cd0,media=cdrom,readonly=on,file=${dir}/windows.iso"))
        }
        if (File(dir, "virtio-win.iso").exists()) {
            cmd.addAll(listOf("-device", "usb-storage,drive=cd1"))
            cmd.addAll(listOf("-drive", "if=none,id=cd1,media=cdrom,readonly=on,file=${dir}/virtio-win.iso"))
        }
        cmd.addAll(listOf("-device", "virtio-net-pci,netdev=n0", "-netdev", "user,id=n0"))
        cmd.addAll(listOf("-device", "virtio-balloon-pci"))
        cmd.addAll(listOf("-vnc", "127.0.0.1:1"))
        cmd.addAll(listOf("-monitor", "unix:${dir}/mon.sock,server,nowait"))
        cmd.addAll(listOf("-rtc", "base=localtime"))
        return cmd
    }

    private fun startVm() {
        val dir = vmDir(this)
        val bin = File(applicationInfo.nativeLibraryDir, QEMU_LIB)
        val missing = listOf("QEMU_EFI.fd", "vars.fd", "windows.qcow2").filter { !File(dir, it).exists() }

        if (!bin.exists() || missing.isNotEmpty()) {
            File(dir, "app.log").appendText("Cannot start. QEMU exists=${bin.exists()} missing=$missing\n")
            finishVm()
            return
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "winbox:vm").also { it.acquire() }

        File(dir, "mon.sock").delete()
        val pb = ProcessBuilder(buildCommand(bin.absolutePath, dir))
        pb.directory(dir)
        pb.redirectErrorStream(true)
        pb.redirectOutput(File(dir, "qemu.log"))
        process = pb.start()
        running = true

        Thread {
            try {
                process?.waitFor()
            } catch (_: Exception) {
            }
            finishVm()
        }.start()
    }

    // Called when QEMU exits (for example Windows ran "shutdown /s /t 0")
    private fun finishVm() {
        running = false
        process = null
        try {
            File(vmDir(this), "mon.sock").delete()
        } catch (_: Exception) {
        }
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        sendBroadcast(Intent(ACTION_STOPPED).setPackage(packageName))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // STOP button: ask Windows to power off, force kill after 30 seconds
    private fun stopVm() {
        Thread {
            try {
                val s = LocalSocket()
                s.connect(
                    LocalSocketAddress(
                        File(vmDir(this), "mon.sock").absolutePath,
                        LocalSocketAddress.Namespace.FILESYSTEM
                    )
                )
                s.outputStream.write("system_powerdown\n".toByteArray())
                s.outputStream.flush()
                s.close()
            } catch (_: Exception) {
            }
            Thread.sleep(30000)
            process?.destroyForcibly()
        }.start()
    }

    override fun onDestroy() {
        process?.destroyForcibly()
        running = false
        super.onDestroy()
    }
}
