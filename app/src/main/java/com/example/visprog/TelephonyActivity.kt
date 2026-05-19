package com.example.visprog

import android.Manifest
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import android.text.Html
import android.text.Spanned
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.visprog.config.ServerConfig
import kotlin.math.abs
import kotlin.math.roundToInt

class TelephonyActivity : AppCompatActivity() {
    private lateinit var tvInfo: TextView
    private lateinit var btnStartService: Button
    private lateinit var btnStopService: Button
    private lateinit var etIp: EditText
    private lateinit var btnSetServer: Button
    private lateinit var btnRefreshCells: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_telephony)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        tvInfo = findViewById(R.id.tv_telephony_info)
        btnStartService = findViewById(R.id.btn_start_service)
        btnStopService = findViewById(R.id.btn_stop_service)
        etIp = findViewById(R.id.et_server_ip)
        btnSetServer = findViewById(R.id.btn_set_server)
        btnRefreshCells = findViewById(R.id.btn_refresh_cells)

        etIp.setText(ServerConfig.serverIp)

        btnSetServer.setOnClickListener {
            val newIp = etIp.text.toString().trim()
            if (newIp.isNotEmpty()) {
                ServerConfig.serverIp = newIp
                Toast.makeText(this, "IP Saved: $newIp", Toast.LENGTH_SHORT).show()
            }
        }

        btnRefreshCells.setOnClickListener {
            updateTelephonyInfo()
        }

        btnStartService.setOnClickListener {
            if (checkPermissions()) {
                if (!checkUsageStatsPermission()) {
                    requestUsageStatsPermission()
                } else {
                    val intent = Intent(this, TelephonyService::class.java)
                    startForegroundService(intent)
                    Toast.makeText(this, "Service Started", Toast.LENGTH_SHORT).show()
                }
            } else {
                requestPermissions()
            }
        }

        btnStopService.setOnClickListener {
            stopService(Intent(this, TelephonyService::class.java))
            Toast.makeText(this, "Service Stopped", Toast.LENGTH_SHORT).show()
        }

        updateTelephonyInfo()
    }

    private fun checkPermissions(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }

    private fun checkUsageStatsPermission(): Boolean {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun requestUsageStatsPermission() {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        startActivity(intent)
        Toast.makeText(this, "Предоставьте доступ к статистике для сбора данных о трафике", Toast.LENGTH_LONG).show()
    }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.FOREGROUND_SERVICE_LOCATION,
                Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC
            ),
            101
        )
    }

    private fun updateTelephonyInfo() {
        val tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
            ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            tvInfo.text = "Нет необходимых разрешений"
            return
        }

        val sb = StringBuilder()
        try {
            tm.allCellInfo?.forEach { info ->
                sb.append(formatCellInfo(info))
                sb.append("<br/><font color='#555555'>──────────────────────────────────────────</font><br/>")
            }
        } catch (e: SecurityException) {
            sb.append("Ошибка доступа: ${e.message}")
        }

        tvInfo.text = if (sb.isEmpty())
            "Данные о сотах не получены"
        else
            fromHtml(sb.toString())
    }

    private fun fromHtml(html: String): Spanned {
        return Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
    }

    private fun formatCellInfo(info: CellInfo): String {
        val type = when (info) {
            is CellInfoLte -> "LTE"
            is CellInfoGsm -> "GSM"
            is CellInfoNr -> "5G NR"
            is CellInfoWcdma -> "WCDMA"
            else -> "Unknown"
        }

        val regColor = if (info.isRegistered) "#4CAF50" else "#F44336"
        val regText = if (info.isRegistered) "REGISTERED" else "NEIGHBOR"

        val sb = StringBuilder()
        sb.append("<b><font color='$regColor'>$type [$regText]</font></b><br/>")

        when (info) {
            is CellInfoLte -> {
                val id = info.cellIdentity
                val ss = info.cellSignalStrength

                val rsrp = if (ss.rsrp != Int.MAX_VALUE) ss.rsrp else -140
                val rsrq = if (ss.rsrq != Int.MAX_VALUE) ss.rsrq else 0
                val rssi = if (ss.rssi != Int.MAX_VALUE) ss.rssi else ss.dbm
                val rssnr = ss.rssnr
                val sinr = if (rssnr != Int.MAX_VALUE && rssnr != Int.MIN_VALUE) {
                    if (abs(rssnr) > 45) (rssnr / 10.0).roundToInt() else rssnr
                } else 0

                sb.append("PCI: <b>${id.pci}</b> | EARFCN: <b>${id.earfcn}</b> | TAC: <b>${id.tac}</b><br/>")
                sb.append("MCC: ${id.mccString} | MNC: ${id.mncString}<br/>")
                sb.append("RSRP: <font color='#2196F3'><b>$rsrp</b></font> dBm | ")
                sb.append("RSRQ: <b>$rsrq</b> dB | ")
                sb.append("SINR: <font color='#00C853'><b>$sinr</b></font> dB<br/>")
                sb.append("RSSI: <b>$rssi</b> dBm | ASU: <b>${ss.asuLevel}</b> | CQI: <b>${ss.cqi}</b><br/>")
                sb.append("Band: <b>${id.bands.joinToString()}</b> | TA: <b>${ss.timingAdvance}</b><br/>")
                sb.append("Cell ID: <b>${id.ci}</b><br/>")
            }

            is CellInfoNr -> {
                val id = info.cellIdentity as CellIdentityNr
                val ss = info.cellSignalStrength as CellSignalStrengthNr

                val ssRsrp = if (ss.ssRsrp != Int.MAX_VALUE) ss.ssRsrp else -140
                val ssRsrq = if (ss.ssRsrq != Int.MAX_VALUE) ss.ssRsrq else 0
                val ssSinr = ss.ssSinr
                val sinr = if (ssSinr != Int.MAX_VALUE && ssSinr != Int.MIN_VALUE) {
                    if (abs(ssSinr) > 45) (ssSinr / 10.0).roundToInt() else ssSinr
                } else 0

                sb.append("PCI: <b>${id.pci}</b> | NR-ARFCN: <b>${id.nrarfcn}</b> | TAC: <b>${id.tac}</b><br/>")
                sb.append("NCI: <b>${id.nci}</b><br/>")
                sb.append("MCC: ${id.mccString} | MNC: ${id.mncString}<br/>")
                sb.append("SS-RSRP: <font color='#2196F3'><b>$ssRsrp</b></font> dBm | ")
                sb.append("SS-RSRQ: <b>$ssRsrq</b> dB | ")
                sb.append("SS-SINR: <font color='#00C853'><b>$sinr</b></font> dB<br/>")
                sb.append("ASU: <b>${ss.asuLevel}</b> | Band: <b>${id.bands.joinToString()}</b><br/>")
            }

            is CellInfoGsm -> {
                val id = info.cellIdentity
                val ss = info.cellSignalStrength
                sb.append("CID: <b>${id.cid}</b> | LAC: <b>${id.lac}</b> | BSIC: <b>${id.bsic}</b><br/>")
                sb.append("ARFCN: <b>${id.arfcn}</b><br/>")
                sb.append("MCC: ${id.mccString} | MNC: ${id.mncString}<br/>")
                sb.append("RSSI: <font color='#2196F3'><b>${ss.dbm}</b></font> dBm | ASU: <b>${ss.asuLevel}</b><br/>")
                sb.append("TA: <b>${ss.timingAdvance}</b><br/>")
            }

            is CellInfoWcdma -> {
                val id = info.cellIdentity
                val ss = info.cellSignalStrength
                sb.append("CID: <b>${id.cid}</b> | LAC: <b>${id.lac}</b> | PSC: <b>${id.psc}</b><br/>")
                sb.append("UARFCN: <b>${id.uarfcn}</b><br/>")
                sb.append("MCC: ${id.mccString} | MNC: ${id.mncString}<br/>")
                sb.append("RSSI: <font color='#2196F3'><b>${ss.dbm}</b></font> dBm | ASU: <b>${ss.asuLevel}</b><br/>")
            }
        }
        return sb.toString()
    }
}
