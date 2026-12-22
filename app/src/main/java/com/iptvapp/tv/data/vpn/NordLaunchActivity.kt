package com.iptvapp.tv.data.vpn

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.content.IntentCompat

/**
 * Passaggio invisibile verso NordVPN: la apre e si chiude subito. Serve per il ritorno: Android lascia tornare
 * davanti un'app in secondo piano solo se ha appena chiuso una propria schermata (entro 10 secondi), e NordVPN
 * di solito si collega in meno di due. Se l'utente intanto preme Home, il permesso decade da solo.
 */
class NordLaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IntentCompat.getParcelableExtra(intent, TARGET, Intent::class.java)?.let { i ->
            runCatching { startActivity(i) }.onFailure { Log.w(NordVpn.TAG, "NordVPN non aperta: ${it.javaClass.simpleName}") }
        }
        finish()
    }

    companion object {
        private const val TARGET = "target"
        fun intent(c: Context, target: Intent): Intent = Intent(c, NordLaunchActivity::class.java).putExtra(TARGET, target)
    }
}
