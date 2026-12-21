package com.photocast.tv.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.photocast.shared.PhotoCastConstants

/**
 * Annonce la TV sur le réseau Wi-Fi local via NSD/mDNS (`_photocast._tcp.`).
 */
class TvNsdAdvertiser(context: Context) {

  private val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
  private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

  private var multicastLock: WifiManager.MulticastLock? = null
  private var registrationListener: NsdManager.RegistrationListener? = null
  private var registered: Boolean = false

  @Synchronized
  fun start(serviceName: String, port: Int) {
    if (registered) return

    multicastLock = wifiManager.createMulticastLock("photocast_tv_mdns").apply {
      setReferenceCounted(false)
      runCatching { acquire() }
    }

    val info = NsdServiceInfo().apply {
      this.serviceName = serviceName
      this.serviceType = PhotoCastConstants.NSD_SERVICE_TYPE
      this.port = port
    }

    val listener = object : NsdManager.RegistrationListener {
      override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {
        registered = true
      }

      override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
        registered = false
      }

      override fun onServiceUnregistered(arg0: NsdServiceInfo) {
        registered = false
      }

      override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
        registered = false
      }
    }

    registrationListener = listener
    runCatching {
      nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }
  }

  @Synchronized
  fun stop() {
    val listener = registrationListener
    registrationListener = null
    if (listener != null) {
      runCatching { nsdManager.unregisterService(listener) }
    }
    registered = false
    runCatching {
      if (multicastLock?.isHeld == true) {
        multicastLock?.release()
      }
    }
    multicastLock = null
  }
}
