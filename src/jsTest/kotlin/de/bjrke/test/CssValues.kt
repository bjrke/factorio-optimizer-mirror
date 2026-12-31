package de.bjrke.test

import web.cssom.Color
import web.cssom.ColorProperty
import web.cssom.Transform
import web.dom.document
import web.html.HtmlTagName

/**
 * Applies [color] to a throwaway element so the browser normalizes its serialization to the legacy
 * form returned by computed styles (`rgb(r, g, b)` rather than `rgb(r g b)`).
 */
fun normalizedColor(color: Color): ColorProperty =
    document.createElement(HtmlTagName.div).also { it.style.color = color }.style.color

/**
 * Applies [transform] to a throwaway element so the browser normalizes its serialization to the
 * form returned by computed styles (`matrix(0, 1, ...)` rather than `matrix(0,1,...)`).
 */
fun normalizedTransform(transform: Transform): Transform =
    document.createElement(HtmlTagName.div).also { it.style.transform = transform }.style.transform
