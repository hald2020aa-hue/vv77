package eu.kanade.tachiyomi.ui.reader.translation

import java.io.File
import javax.imageio.ImageIO

/** Desktop ONNX Runtime 1.20.0. Compile with the translation sources in the same Kotlin module. */
fun main(args: Array<String>) {
    val directory = File(args.single())
    val inputs = directory.listFiles().orEmpty().filter { it.extension == "png" }.sorted()
    check(inputs.size == 6)
    val failures = mutableListOf<String>()
    StudioBalloonModel { File("app/src/main/assets/studio-balloon/model_fp32.onnx").readBytes() }.use { model ->
        for (file in inputs) {
            val image = ImageIO.read(file)
            val w = image.width
            val h = image.height
            val pixels = image.getRGB(0, 0, w, h, null, 0, w)
            val truth = File(directory, file.nameWithoutExtension + ".mask").readBytes()
            check(truth.size == w*h)
            for (multi in listOf(false, true)) {
                val result = checkNotNull(model.predict(pixels, w, h, multi))
                var intersection = 0
                var union = 0
                var credit = 0
                for (i in pixels.indices) {
                    val detected = result.containsPixel(i)
                    val expected = truth[i].toInt() != 0
                    if (expected && detected) intersection++
                    if (expected || detected) union++
                    if (detected && i/w in 520..579) credit++
                }
                val iou = intersection.toDouble() / union
                println("${file.name} multi=$multi IoU=$iou credit=$credit regions=${result.regions().size}")
                if (multi && (!(iou >= .90) || credit != 0 || result.regions().size != 1)) {
                    failures.add(file.name)
                }
            }
        }
    }
    check(failures.isEmpty()) { "Segmentation regressions: $failures" }
}
