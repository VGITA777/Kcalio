package com.kcalio.app.data.ai

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidNetworkMonitorInstrumentedTest {

    @Test
    fun targetContextMonitorInitializesReadsStateAndClosesIdempotently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val monitor = AndroidNetworkMonitor(context)
        val initialOnline = monitor.isOnline.value
        assertTrue(monitor.isOnline.replayCache == listOf(initialOnline))

        monitor.close()
        // Idempotent second close must not throw
        monitor.close()
    }

    @Test
    fun nullConnectivityManagerFallsBackToOfflineAndClosesSafely() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val wrapped = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? =
                if (name == Context.CONNECTIVITY_SERVICE) null else super.getSystemService(name)
        }

        val monitor = AndroidNetworkMonitor(wrapped)
        assertFalse(monitor.isOnline.value)
        monitor.close()
        monitor.close()
    }

    @Test
    fun securityExceptionFromGetSystemServiceFallsBackToOfflineAndClosesSafely() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val wrapped = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? {
                if (name == Context.CONNECTIVITY_SERVICE) {
                    throw SecurityException("Blocked connectivity service access")
                }
                return super.getSystemService(name)
            }
        }

        val monitor = AndroidNetworkMonitor(wrapped)
        assertFalse(monitor.isOnline.value)
        monitor.close()
        monitor.close()
    }
}
