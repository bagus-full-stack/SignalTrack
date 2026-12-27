package dev.assami.signaltrack.core.identity

private val VENDORS =
    mapOf(
        0x004C to "Apple",
        0x0006 to "Microsoft",
        0x0075 to "Samsung",
        0x00E0 to "Google",
        0x0059 to "Nordic Semiconductor",
        0x0157 to "Huami",
    )

/** Fabricants les plus courants (identifiants Bluetooth SIG), null si inconnu. */
fun vendorName(manufacturerId: Int?): String? = VENDORS[manufacturerId]

val commonVendorIds: List<Int> = VENDORS.keys.toList()
