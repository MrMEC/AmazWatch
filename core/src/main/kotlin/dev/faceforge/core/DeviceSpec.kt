package dev.faceforge.core

/**
 * Everything that is specific to one watch model lives here.
 *
 * VERIFY when Zepp OS or the watch firmware changes:
 *   https://docs.zepp.com/docs/reference/related-resources/device-list/
 */
data class DeviceSpec(
    val name: String,
    val screenSize: Int,
    val previewSize: Int,
    val deviceSources: List<Int>,
    /** app.json -> runtime.apiVersion. See the note on [GTR_4]. */
    val apiCompatible: String,
    val apiTarget: String,
    val apiMin: String,
    /**
     * How the chip stores images with transparency. true: colours already multiplied by alpha
     * (NXP chips). false: colours left as they are (ZPS chips). The wrong one gives edges a halo.
     */
    val premultipliedImages: Boolean,
    /** Text the watch's Bluetooth name contains. VERIFY: it can change with firmware. */
    val bluetoothName: String,
) {
    val center: Int get() = screenSize / 2

    companion object {
        /**
         * Amazfit GTR 4. The faces target API 1.0 on purpose: that is the level where `hmUI` is a
         * global, so no JS bundler is needed on the phone. The watch itself supports API 3.5.
         */
        val GTR_4 = DeviceSpec(
            name = "Amazfit GTR 4",
            screenSize = 466,
            previewSize = 314,
            deviceSources = listOf(7930112, 7930113, 7864577), // 7930112 is mainland China
            apiCompatible = "1.0.0",
            apiTarget = "1.0.1",
            apiMin = "1.0",
            premultipliedImages = true,
            bluetoothName = "GTR 4",
        )

        /**
         * Amazfit Active 2 (Round). NOT the Active 2 (Square), which is 390 x 450 and has
         * different deviceSource values.
         *
         * The watch itself runs Zepp OS 5.0 / API_LEVEL 4.2, but the faces target API 1.0 on
         * purpose: that is the level where `hmUI` is a global, so no JS bundler is needed on
         * the phone. Newer firmware still runs it. If a future firmware drops 1.0 support,
         * raise these values AND switch the script to `import ui from '@zos/ui'`, which then
         * needs the Zeus CLI to bundle it.
         */
        val ACTIVE_2_ROUND = DeviceSpec(
            name = "Amazfit Active 2 (Round)",
            screenSize = 466,
            previewSize = 314,
            // 8913152 and 10092800 are the mainland China variants.
            deviceSources = listOf(
                8913152, 8913153, 8913155, 8913159,
                10092800, 10092801, 10092803, 10092807,
            ),
            apiCompatible = "1.0.0",
            apiTarget = "1.0.1",
            apiMin = "1.0",
            premultipliedImages = false,
            bluetoothName = "Active 2",
        )
    }
}
