package com.facelock

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.facelock.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var dpm: DevicePolicyManager
    private lateinit var adminComp: ComponentName

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        adminComp = ComponentName(this, AdminReceiver::class.java)

        binding.btnRegister.setOnClickListener {
            startActivity(Intent(this, SetupFaceActivity::class.java))
        }
        binding.btnToggle.setOnClickListener {
            if (MonitorService.isRunning) {
                stopService(Intent(this, MonitorService::class.java))
                updateUI()
            } else {
                if (!dpm.isAdminActive(adminComp)) requestAdmin()
                else startForegroundService(Intent(this, MonitorService::class.java)).also { updateUI() }
            }
        }
    }

    override fun onResume() { super.onResume(); updateUI() }

    private fun updateUI() {
        val registered = FaceStore.hasReference(this)
        binding.tvStatus.text = when {
            !registered -> "Step 1: tap Register My Face"
            MonitorService.isRunning -> "Protection is ON"
            else -> "Protection is OFF"
        }
        binding.btnToggle.isEnabled = registered
        binding.btnToggle.text = if (MonitorService.isRunning) "Stop Protection" else "Start Protection"
    }

    @Suppress("DEPRECATION")
    private fun requestAdmin() {
        startActivityForResult(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComp)
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Required to lock screen when an unrecognized face is detected.")
            }, 1001
        )
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1001 && dpm.isAdminActive(adminComp)) {
            startForegroundService(Intent(this, MonitorService::class.java))
            updateUI()
        }
    }
}
