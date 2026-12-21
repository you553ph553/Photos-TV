package com.photocast.shared

/**
 * Constantes partagées entre le téléphone (:phone) et le téléviseur (:tv).
 * Aucune URL cloud, aucune clé secrète ni identifiant de suivi.
 */
object PhotoCastConstants {
  const val NSD_SERVICE_TYPE: String = "_photocast._tcp."
  const val NSD_SERVICE_NAME_PREFIX: String = "PhotoCast"
  const val TEMP_CACHE_DIR_NAME: String = "photocast_tmp"

  const val PAIRING_CODE_LENGTH: Int = 6
  const val PAIRING_CODE_TTL_SECONDS: Long = 60L
  const val PAIRING_MAX_ATTEMPTS: Int = 3

  const val MAX_PHOTO_DIMENSION_PX: Int = 3840
  const val DEFAULT_HTTPS_PORT: Int = 8443
}
