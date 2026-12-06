package com.kvieta.companion.family

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

class FamilyDeviceAdmin : DeviceAdminReceiver()

class FamilyBudgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(CLOSE_BUDGET, Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED) && ManagedFamilyDevice.isOwner(context)) {
            runCatching { ManagedFamilyDevice(context).close() }
        }
    }

    companion object { const val CLOSE_BUDGET = "com.kvieta.companion.family.CLOSE_BUDGET" }
}

class FamilyProvisioningActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) when (intent.action) {
            DevicePolicyManager.ACTION_GET_PROVISIONING_MODE -> {
                val allowed = intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
                val managed = DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
                if (allowed?.contains(managed) == true) {
                    setResult(RESULT_OK, Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, managed))
                }
            }
            DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE ->
                if (ManagedFamilyDevice.isOwner(this)) setResult(RESULT_OK)
        }
        finish()
    }
}
