package com.budget.householdbook.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.budget.householdbook.domain.repository.ExportFolderWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * CSV 예약 저장: 사용자가 폴더 선택 창(ACTION_OPEN_DOCUMENT_TREE)에서 고른 폴더에만 씀 (저장소 권한 없음)
 */
class AndroidExportFolderWriter(private val context: Context) : ExportFolderWriter {

    private val resolver get() = context.contentResolver

    override suspend fun keepAccess(folderUri: String): String = withContext(Dispatchers.IO) {
        val tree = Uri.parse(folderUri)
        resolver.takePersistableUriPermission(tree, ACCESS_FLAGS)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(folder, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: "고른 폴더"
    }

    override suspend fun releaseAccess(folderUri: String) {
        // 이미 사라진 권한이면 무시
        runCatching { resolver.releasePersistableUriPermission(Uri.parse(folderUri), ACCESS_FLAGS) }
    }

    override suspend fun writeText(folderUri: String, fileName: String, text: String) = withContext(Dispatchers.IO) {
        val tree = Uri.parse(folderUri)
        val folderId = DocumentsContract.getTreeDocumentId(tree)
        // 같은 이름이 있으면 'OO (1).csv'를 만들지 않고 새 내용으로 바꿈
        val existing = findChild(tree, folderId, fileName)
        val file = existing
            ?: DocumentsContract.createDocument(
                resolver, DocumentsContract.buildDocumentUriUsingTree(tree, folderId), "text/csv", fileName
            )
            ?: error("파일을 만들지 못했습니다.")
        try {
            val stream = resolver.openOutputStream(file, "wt") ?: error("파일을 열지 못했습니다.")
            stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        } catch (e: Exception) {
            // 쓰다 만 새 파일은 남기지 않음
            if (existing == null) runCatching { DocumentsContract.deleteDocument(resolver, file) }
            throw e
        }
    }

    private fun findChild(tree: Uri, folderId: String, fileName: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        val cursor = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?: error("폴더를 열지 못했습니다.")
        return cursor.use {
            while (it.moveToNext()) {
                if (it.getString(1) == fileName) return@use DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
            }
            null
        }
    }

    private companion object {
        const val ACCESS_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
