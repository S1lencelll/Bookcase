package com.starreader.app.data.circle

import platform.Foundation.NSString
import platform.Foundation.precomposedStringWithCompatibilityMapping

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun canonicalWork(value:String):String = (value as NSString).precomposedStringWithCompatibilityMapping
