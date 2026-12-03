package com.otomater.callslite

import android.content.Context
import android.provider.CallLog
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class SyncWorker(private val ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val r = runSyncResult(ctx)
        // A caught failure (network/permission/server) must trigger WorkManager's own
        // exponential backoff, not just wait for the next 15-minute periodic tick.
        return if (r.failed) Result.retry() else Result.success()
    }

    companion object {
        fun schedulePeriodic(c: Context) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build()
            androidx.work.WorkManager.getInstance(c)
                .enqueueUniquePeriodicWork("otm_periodic", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        private fun http(base: String, key: String, path: String): HttpURLConnection {
            val con = URL(base + path).openConnection() as HttpURLConnection
            con.connectTimeout = 15000
            con.readTimeout = 60000
            con.setRequestProperty("Authorization", "Bearer $key")
            return con
        }

        fun ping(c: Context): String {
            return try {
                val con = http(Prefs.url(c), Prefs.key(c), "/otm/mobile/ping")
                con.requestMethod = "POST"
                con.doOutput = true
                con.outputStream.use { it.write("{}".toByteArray()) }
                val txt = (if (con.responseCode in 200..299) con.inputStream else con.errorStream)
                    ?.bufferedReader()?.readText() ?: ""
                if (con.responseCode == 200) "Connected as " + JSONObject(txt).optString("name")
                else "Not connected: check the server address and the API key (HTTP ${con.responseCode})"
            } catch (e: Exception) {
                "Not connected: " + (e.message ?: e.javaClass.simpleName)
            }
        }

        /** UI-facing: just the status text (kept for MainActivity's buttons). */
        fun runSync(c: Context): String = runSyncResult(c).message

        data class SyncOutcome(val message: String, val failed: Boolean)

        @Synchronized
        fun runSyncResult(c: Context): SyncOutcome {
            val base = Prefs.url(c)
            val key = Prefs.key(c)
            if (base.isEmpty() || key.isEmpty()) {
                return SyncOutcome("Enter the server address and API key first", false)
            }
            var failed = false
            val msg = try {
                val sent = sendCalls(c, base, key)
                "$sent call(s) sent"
            } catch (e: SecurityException) {
                failed = true
                "Permission missing: allow Call log access"
            } catch (e: Exception) {
                failed = true
                "Will retry: " + (e.message ?: e.javaClass.simpleName)
            }
            val stamp = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())
            val full = "$stamp - $msg"
            Prefs.setStatus(c, full)
            return SyncOutcome(full, failed)
        }

        // ── calls ─────────────────────────────────────────────────────────────
        private fun sendCalls(c: Context, base: String, key: String): Int {
            val since = minOf(Prefs.lastDate(c), System.currentTimeMillis() - 6L * 3600 * 1000)
            val calls = JSONArray()
            var newest = Prefs.lastDate(c)
            val cols = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.TYPE,
                CallLog.Calls.DATE, CallLog.Calls.DURATION)
            c.contentResolver.query(CallLog.Calls.CONTENT_URI, cols, "${CallLog.Calls.DATE} > ?",
                arrayOf(since.toString()), "${CallLog.Calls.DATE} ASC")?.use { cur ->
                while (cur.moveToNext() && calls.length() < 200) {
                    val number = cur.getString(1) ?: continue
                    val dir = when (cur.getInt(2)) {
                        CallLog.Calls.OUTGOING_TYPE -> "out"
                        CallLog.Calls.INCOMING_TYPE -> "in"
                        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> "missed"
                        else -> continue
                    }
                    val date = cur.getLong(3)
                    calls.put(JSONObject().put("id", "${date}_${cur.getLong(0)}").put("number", number)
                        .put("direction", dir).put("time", date).put("duration", cur.getLong(4)))
                    if (date > newest) newest = date
                }
            }
            if (calls.length() == 0) return 0
            val con = http(base, key, "/otm/mobile/calls")
            con.requestMethod = "POST"
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.outputStream.use { it.write(JSONObject().put("calls", calls).toString().toByteArray()) }
            if (con.responseCode != 200) error("server answered ${con.responseCode}")
            val res = JSONObject(con.inputStream.bufferedReader().readText()).getJSONArray("results")
            var matched = 0
            for (i in 0 until res.length()) {
                if (res.getJSONObject(i).optBoolean("matched")) matched++
            }
            Prefs.setLastDate(c, newest)
            return matched
        }

    }
}
