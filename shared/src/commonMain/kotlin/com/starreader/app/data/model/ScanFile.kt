package com.starreader.app.data.model

data class ScanFile<Id : Any>(val uri: Id, val name: String, val parent: String, val size: Long)
