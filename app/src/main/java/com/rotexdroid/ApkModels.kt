package com.rotexdroid

import java.io.File

data class ApkPart(
    val file: File,
    val displayName: String,
    val isBase: Boolean
)

data class AssetNode(
    val path: String,
    val displayName: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L
)
