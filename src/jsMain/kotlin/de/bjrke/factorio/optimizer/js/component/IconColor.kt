package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.core.model.IconLayer
import de.bjrke.factorio.optimizer.common.core.model.iconLayers
import js.promise.Promise
import js.promise.await
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import react.useEffect
import react.useState
import web.canvas.CanvasRenderingContext2D
import web.canvas.ID
import web.dom.document
import web.html.HTMLImageElement
import web.html.HtmlTagName

private val iconColorScope = CoroutineScope(Dispatchers.Default)
private val iconColorCache = mutableMapOf<String, Promise<String?>>()

/** Returns the prominent icon color as CSS, or null when the icon cannot be read. */
internal fun iconColor(name: String): Promise<String?> =
    iconColorCache.getOrPut(name) {
        Promise<String?> { resolve ->
            iconColorScope.launch {
                resolve(runCatching { loadIconColor(name) }.getOrNull())
            }
        }
    }

private suspend fun loadIconColor(name: String): String? {
    val layers = iconLayers(name)
    val images = layers.map { layer ->
        val image = document.createElement(HtmlTagName.img)
        image.src = "icons/${layer.file}.png"
        image.decodeAsync().await()
        image
    }
    return compositeIconColor(layers, images)
}

/** Draws layers exactly as the icon component positions them, then analyzes the composite. */
private fun compositeIconColor(
    layers: List<IconLayer>,
    images: List<HTMLImageElement>,
): String? {
    val first = images.firstOrNull() ?: return null
    val width = first.naturalWidth
    val height = first.naturalHeight
    if (width == 0 || height == 0) return null

    val canvas = document.createElement(HtmlTagName.canvas)
    canvas.width = width
    canvas.height = height
    val context = canvas.getContext(CanvasRenderingContext2D.ID) ?: return null
    layers.zip(images).forEach { (layer, image) ->
        val layerWidth = width * layer.scale
        val layerHeight = height * layer.scale
        val left = layer.left?.times(width) ?: ((width - layerWidth) / 2.0)
        val top = layer.top?.times(height) ?: ((height - layerHeight) / 2.0)
        context.drawImage(image, left, top, layerWidth, layerHeight)
    }

    val data = context.getImageData(0, 0, width, height).data
    val rgba = IntArray(data.length) { data[it].toInt() }
    return dominantIconColor(rgba)?.toCss()
}

/** A row tint that stays neutral until its icon has loaded and been analyzed. */
internal fun useIconColor(name: String): String? {
    val (color, setColor) = useState<String?>(null)
    useEffect(name) {
        setColor(null)
        setColor(iconColor(name).await())
    }
    return color
}
