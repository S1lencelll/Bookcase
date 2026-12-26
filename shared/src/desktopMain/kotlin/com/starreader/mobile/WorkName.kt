package com.starreader.app.data.circle

import java.text.Normalizer

internal actual fun canonicalWork(value:String):String = Normalizer.normalize(value, Normalizer.Form.NFKC)
