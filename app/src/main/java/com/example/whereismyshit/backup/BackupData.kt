package com.example.whereismyshit.backup

data class BackupData(
    val version: Int,
    val shits: List<BackupShit>
)

data class BackupShit(
    val id: Int,
    val name: String,
    val isContainer: Boolean,
    val parentId: Int?,
    val imageFile: String?
)