package com.starreader.app.data.circle

import java.security.MessageDigest
import java.text.Normalizer

internal fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun normalizeWork(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .trim().removeSurrounding("《","》").lowercase().filterNot { it.isWhitespace() }
