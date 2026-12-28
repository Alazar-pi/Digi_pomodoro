package com.francorolhaiser.digi.phone.storage

/**
 * Persistence belongs to the individual, not to the APK version.
 * Do not rename these identifiers during a component upgrade.
 * Future incompatible schema changes must use explicit migrators.
 */
internal object StorageContract {
    const val IDENTITY = "digi_identity_v1"
    const val BODY_AND_SETTINGS = "phone_v04"
    const val DIAGNOSTICS = "digi_diagnostic_v1"
    const val COGNITION = "digi_brain_v06"
    const val MODEL_TRANSFER = "digi_model_transfer"
    const val APP_USAGE = "digi_app_usage"
    const val MODEL_DIRECTORY = "brain"
}
