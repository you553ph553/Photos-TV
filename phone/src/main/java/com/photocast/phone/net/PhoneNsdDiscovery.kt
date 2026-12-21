package com.photocast.phone.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.security.LocalNetworkValidator
import java.util.ArrayDeque
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveredTv(
  val serviceName: String,
  val host: String,
  val port: Int,
)

/**
 * Découverte mDNS/NSD des téléviseurs PhotoCast (`_photocast._tcp.`).
 * Résout les services en file d'attente séquentielle pour éviter FAILURE_ALREADY_ACTIVE.
 */
class PhoneNsdDiscovery(context: Context) {

  private val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
  private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

  private val _devices = MutableStateFlow<List<DiscoveredTv>>(emptyList())
  val devices: StateFlow<List<DiscoveredTv>> = _devices.asStateFlow()

  private val _isSearching = MutableStateFlow(false)
  val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

  private val resolveQueue = ArrayDeque<NsdServiceInfo>()
  private var resolving = false
  private var discoveryListener: NsdManager.DiscoveryListener? = null
  private var multicastLock: WifiManager.MulticastLock? = null

  @Synchronized
  fun startDiscovery() {
    stopDiscovery()
    _devices.value = emptyList()
    _isSearching.value = true

    multicastLock = wifiManager.createMulticastLock("photocast_phone_mdns").apply {
      setReferenceCounted(false)
      runCatching { acquire() }
    }

    val listener = object : NsdManager.DiscoveryListener {
      override fun onDiscoveryStarted(regType: String) {
        _isSearching.value = true
      }

      override fun onServiceFound(service: NsdServiceInfo) {
        if (!service.serviceType.contains("_photocast._tcp")) return
        enqueueResolve(service)
      }

      override fun onServiceLost(service: NsdServiceInfo) {
        val name = service.serviceName ?: return
        _devices.value = _devices.value.filterNot { it.serviceName == name }
      }

      override fun onDiscoveryStopped(serviceType: String) {
        _isSearching.value = false
      }

      override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
        _isSearching.value = false
        stopDiscovery()
      }

      override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
        _isSearching.value = false
      }
    }

    discoveryListener = listener
    runCatching {
      nsdManager.discoverServices(
        PhotoCastConstants.NSD_SERVICE_TYPE,
        NsdManager.PROTOCOL_DNS_SD,
        listener,
      )
    }.onFailure {
      _isSearching.value = false
      releaseLock()
    }
  }

  @Synchronized
  fun stopDiscovery() {
    val listener = discoveryListener
    discoveryListener = null
    if (listener != null) {
      runCatching { nsdManager.stopServiceDiscovery(listener) }
    }
    resolveQueue.clear()
    resolving = false
    _isSearching.value = false
    releaseLock()
  }

  @Synchronized
  private fun enqueueResolve(service: NsdServiceInfo) {
    if (resolveQueue.any { it.serviceName == service.serviceName }) return
    resolveQueue.addLast(service)
    resolveNext()
  }

  @Synchronized
  private fun resolveNext() {
    if (resolving) return
    val next = resolveQueue.pollFirst() ?: return
    resolving = true

    @Suppress("DEPRECATION")
    runCatching {
      nsdManager.resolveService(
        next,
        object : NsdManager.ResolveListener {
          override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            onResolveComplete()
          }

          override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
            val hostAddr = serviceInfo.host
            val hostIp = hostAddr?.hostAddress
            if (hostAddr != null && hostIp != null && LocalNetworkValidator.isLocalAddress(hostAddr)) {
              val item = DiscoveredTv(
                serviceName = serviceInfo.serviceName ?: "Google TV",
                host = hostIp,
                port = serviceInfo.port,
              )
              val current = _devices.value.filterNot { it.host == item.host && it.port == item.port }
              _devices.value = current + item
            }
            onResolveComplete()
          }
        },
      )
    }.onFailure {
      onResolveComplete()
    }
  }

  @Synchronized
  private fun onResolveComplete() {
    resolving = false
    resolveNext()
  }

  private fun releaseLock() {
    runCatching {
      if (multicastLock?.isHeld == true) {
        multicastLock?.release()
      }
    }
    multicastLock = null
  }
}
