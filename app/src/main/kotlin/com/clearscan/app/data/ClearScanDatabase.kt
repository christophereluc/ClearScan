package com.clearscan.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class ClearScanDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE folders (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                color_hex INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE documents (
                id TEXT PRIMARY KEY NOT NULL,
                title TEXT NOT NULL,
                folder_id TEXT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(folder_id) REFERENCES folders(id) ON DELETE SET NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE pages (
                id TEXT PRIMARY KEY NOT NULL,
                document_id TEXT NOT NULL,
                page_index INTEGER NOT NULL,
                raw_image_path TEXT NOT NULL,
                processed_image_path TEXT NOT NULL,
                thumbnail_path TEXT NOT NULL,
                corners TEXT NOT NULL,
                rotation_degrees INTEGER NOT NULL DEFAULT 0,
                filter TEXT NOT NULL DEFAULT 'MAGIC_COLOR',
                brightness REAL NOT NULL DEFAULT 0.0,
                contrast REAL NOT NULL DEFAULT 1.0,
                ocr_text TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )

        db.execSQL("CREATE INDEX idx_pages_document_id ON pages(document_id, page_index)")
        db.execSQL("CREATE INDEX idx_documents_folder_id ON documents(folder_id)")

        seedDefaultFolders(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Initial version 1 schema
    }

    private fun seedDefaultFolders(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val defaults = listOf(
            Triple("folder_receipts", "Receipts", 0xFF0D6E6EL),
            Triple("folder_ids", "IDs & Forms", 0xFF2B6CB0L),
            Triple("folder_work", "Work", 0xFF6B46C1L),
            Triple("folder_notes", "Notes", 0xFFD97706L),
        )
        defaults.forEachIndexed { index, (id, name, color) ->
            val values = ContentValues().apply {
                put("id", id)
                put("name", name)
                put("color_hex", color)
                put("created_at", now + index)
            }
            db.insert("folders", null, values)
        }
    }

    companion object {
        private const val DB_NAME = "clearscan.db"
        private const val DB_VERSION = 1
    }
}
