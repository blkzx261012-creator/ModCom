package com.modcom

/**
 * Perfis dos aparelhos. Os limites são ESTIMATIVAS pra não travar o jogo,
 * não medições reais. O limite de textura usa a RAM real do aparelho.
 */
data class DeviceProfile(
    val name: String,
    val chip: String,
    val maxTextureLowRam: Int,   // px quando RAM < 6 GB
    val maxTextureHighRam: Int,  // px quando RAM >= 6 GB
    val maxPackMb: Int
) {
    fun maxTexture(ramGb: Double): Int =
        if (ramGb < 6.0) maxTextureLowRam else maxTextureHighRam
}

object DeviceProfiles {
    val all = listOf(
        DeviceProfile("Poco X5 5G", "Snapdragon 695", 128, 256, 60),
        DeviceProfile("Redmi Note 14 4G", "MediaTek Helio G99 Ultra", 128, 256, 60),
        DeviceProfile("Samsung Galaxy A15", "MediaTek Helio G99", 64, 128, 40)
    )
}
