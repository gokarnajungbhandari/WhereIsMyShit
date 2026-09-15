package com.example.whereismyshit.backup

class BackupManager {
    suspend fun createBackup() {
        // Get everything from Room
        // Create JSON
        // Add pictures
        // Create ZIP
    }

    suspend fun restoreBackup() {
        // Open ZIP
        // Validate it
        // Read JSON
        // Restore pictures
        // Restore Room
    }
}