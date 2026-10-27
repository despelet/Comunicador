package com.comunic.sync

import android.content.ContentValues.TAG
import android.content.Context
import android.util.Log
import com.comunic.data.db.AppDatabase
import com.comunic.data.entity.CategoryEntity
import com.comunic.data.entity.CategoryItemEntity
import com.comunic.data.entity.MediaEntity
import com.comunic.session.SessionManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import android.net.Uri
import com.comunic.dialog.SyncProgressDialog
import com.google.firebase.FirebaseException
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

class CloudSyncRepository(
    private val context: Context
) {

    private val db = AppDatabase.getDatabase(context)
    private val sessionManager = SessionManager(context)
    private val firestore = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()
    private val storage = FirebaseStorage.getInstance()




    suspend fun uploadAll(
        syncDialog: SyncProgressDialog? = null
    ) {
        val firebaseUser = auth.currentUser ?: run {
            Log.w(TAG, "No hay usuario Firebase conectado")
            return
        }

        val uid = firebaseUser.uid
        val userId = sessionManager.getCurrentUserId()

        Log.d(TAG, "uploadAll uid=$uid userId=$userId")

        ejecutarEtapa(uid, "uploadProfile") {
            uploadProfile(
                uid = uid,
                displayName = firebaseUser.displayName
                    ?: sessionManager.getDisplayName()
                    ?: "",
                email = firebaseUser.email ?: ""
            )
        }

        ejecutarEtapa(uid, "uploadCategories") {
            uploadCategories(userId)
        }

        ejecutarEtapa(uid, "uploadCategoryItems") {
            uploadCategoryItems(userId)
        }

        ejecutarEtapa(uid, "uploadMedia") {
            uploadMedia(
                userId = userId,
                syncDialog = syncDialog
            )
        }

        ejecutarEtapa(uid, "updateLastSync") {
            firestore.collection("users")
                .document(uid)
                .update(
                    "lastSync",
                    System.currentTimeMillis()
                )
                .await()
        }

        sessionManager.setLastSyncAt(System.currentTimeMillis())

        Log.d(TAG, "uploadAll finalizado")
    }




    private suspend fun uploadProfile(uid: String, displayName: String, email: String) {

        val ref = firestore.collection("users").document(uid)
        ref.set(
            mapOf(
                "uid" to uid,
                "displayName" to displayName,
                "email" to email,
                "updatedAt" to System.currentTimeMillis()
            )
        ).await()
        Log.d(TAG, "Perfil subido")
    }

    private suspend fun uploadCategories(userId: String) {

        val categories = db.categoryDao().getAllCategoriesForSync(userId)

        val uid = auth.currentUser?.uid ?: return
        val batch = firestore.batch()

        categories.forEach { category ->
            val ref =
                firestore
                    .collection("users")
                    .document(uid)
                    .collection("categories")
                    .document(category.categoryId)

            batch.set(
                ref,
                mapOf(
                    "categoryId" to category.categoryId,
                    "name" to category.name,
                    "orderIndex" to category.orderIndex,
                    "createdAt" to category.createdAt,
                    "updatedAt" to category.updatedAt,
                    "packId" to category.packId,
                    "isSystem" to category.isSystem,
                    "isDeleted" to category.isDeleted,
                    "ownerUserId" to category.ownerUserId
                )
            )
        }

        batch.commit().await()

        Log.d(TAG, "Categorías subidas: ${categories.size}")
    }

    private suspend fun uploadCategoryItems(userId: String) {
        val items = db.categoryDao().getAllCategoryItemsForSync(userId)
        val uid = auth.currentUser?.uid ?: return
        val batch = firestore.batch()

        items.forEach { item ->
            val ref = firestore.collection("users").document(uid).collection("category_items").document(item.placementId)

            batch.set(
                ref,
                mapOf(
                    "placementId" to item.placementId,
                    "categoryId" to item.categoryId,
                    "itemKey" to item.itemKey,
                    "orderIndex" to item.orderIndex,
                    "createdAt" to item.createdAt,
                    "updatedAt" to item.updatedAt,
                    "isDeleted" to item.isDeleted,
                    "ownerUserId" to item.ownerUserId
                )
            )
        }

        batch.commit().await()
        Log.d(TAG, "CategoryItems subidos: ${items.size}")
    }


    private suspend fun uploadMedia(
        userId: String,
        syncDialog: SyncProgressDialog?
    ) {
        verificarMediaLocal(userId)

        val mediaItems = db.mediaDao()
            .getMediaForUpload(userId)
            .filter { media ->
                val file = File(Uri.parse(media.localUri).path ?: "")

                if (!file.exists()) {
                    Log.w(
                        TAG,
                        "No se sincroniza ${media.displayName}: archivo inexistente."
                    )
                }

                file.exists()
            }

        val uid = auth.currentUser?.uid ?: return

        val remoteMediaMap = firestore
            .collection("users")
            .document(uid)
            .collection("media_items")
            .get()
            .await()
            .documents
            .associate { doc ->
                val mediaId = doc.getString("mediaId") ?: doc.id

                mediaId to RemoteMediaInfo(
                    contentHash = doc.getString("contentHash").orEmpty(),
                    storagePath = doc.getString("storagePath").orEmpty(),
                    updatedAt = doc.getLong("updatedAt") ?: 0L
                )
            }

        val batch = firestore.batch()
        val total = mediaItems.size

        mediaItems.forEachIndexed { index, media ->
            currentCoroutineContext().ensureActive()

            try {
                syncDialog?.updateProgress(
                    current = index,
                    total = total,
                    estado = "Subiendo archivos",
                    detalle = media.displayName
                )

                val remoteMedia = remoteMediaMap[media.mediaId]
                val needsUpload =
                    remoteMedia?.contentHash != media.contentHash

                Log.d(
                    TAG,
                    "MEDIA_UPLOAD_START index=$index " +
                            "mediaId=${media.mediaId} " +
                            "nombre=${media.displayName} " +
                            "needsUpload=$needsUpload"
                )

                val defaultStoragePath =
                    "users/$uid/media/${media.mediaId}." +
                            if (media.mediaType == "video") "mp4" else "jpg"

                val storagePath = if (needsUpload) {
                    uploadMediaFile(
                        uid = uid,
                        mediaId = media.mediaId,
                        localUri = media.localUri,
                        mediaType = media.mediaType
                    )
                } else {
                    remoteMedia?.storagePath
                        ?.takeIf { it.isNotBlank() }
                        ?: defaultStoragePath
                }

                val ref = firestore
                    .collection("users")
                    .document(uid)
                    .collection("media_items")
                    .document(media.mediaId)

                batch.set(
                    ref,
                    mapOf(
                        "mediaId" to media.mediaId,
                        "displayName" to media.displayName,
                        "localUri" to media.localUri,
                        "mediaType" to media.mediaType,
                        "storagePath" to storagePath,
                        "contentHash" to media.contentHash,
                        "createdAt" to media.createdAt,
                        "updatedAt" to media.updatedAt,
                        "isDeleted" to media.isDeleted,
                        "ownerUserId" to media.ownerUserId
                    )
                )

                syncDialog?.updateProgress(
                    current = index + 1,
                    total = total,
                    estado = "Subiendo archivos",
                    detalle = media.displayName
                )

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "SYNC_MEDIA_ERROR index=$index " +
                            "mediaId=${media.mediaId} " +
                            "nombre=${media.displayName}",
                    e
                )

                registrarDiagnostico(
                    uid = uid,
                    etapa = "uploadMedia_item",
                    error = e,
                    elemento = media.displayName
                )

                throw e
            }
        }

        try {
            batch.commit().await()

        } catch (e: CancellationException) {
            throw e

        } catch (e: Exception) {
            Log.e(TAG, "Error confirmando batch de media", e)

            registrarDiagnostico(
                uid = uid,
                etapa = "uploadMedia_batchCommit",
                error = e
            )

            throw e
        }

        Log.d(TAG, "Media subidos: ${mediaItems.size}")
    }



    private suspend fun uploadMediaFile(
        uid: String,
        mediaId: String,
        localUri: String,
        mediaType: String
    ): String {

        // uploadMediaFile() sube un archivo local a Firebase Storage y devuelve la ruta de almacenamiento remota.
        // lo sube solo si el archivo existe localmente. Si no existe, registra una advertencia y devuelve una cadena vacía.
        // la decision queda en uploadMedia()

        val uri = Uri.parse(localUri)
        val file = File(uri.path ?: "")

        if (!file.exists()) {
            Log.w(TAG, "Archivo local no existe para mediaId=$mediaId uri=$localUri")
            return ""
        }

        val extension =
            if (mediaType == "video") {
                "mp4"
            } else {
                "jpg"
            }

        val storagePath = "users/$uid/media/$mediaId.$extension"

        storage
            .reference
            .child(storagePath)
            .putFile(Uri.fromFile(file))
            .await()

        Log.d(TAG, "Archivo subido: $storagePath")

            return storagePath
        }






    ///////////////// DOWNLOAD

    suspend fun downloadAll(
        syncDialog: SyncProgressDialog? = null
    ) {
        val firebaseUser = auth.currentUser ?: run {
            Log.w(TAG, "No hay usuario Firebase conectado")
            return
        }

        val uid = firebaseUser.uid

        try {
            sessionManager.setCurrentUserId(uid)

            ejecutarEtapa(uid, "downloadProfile") {
                downloadProfile(uid)
            }

            ejecutarEtapa(uid, "downloadCategories") {
                downloadCategories(uid)
            }

            ejecutarEtapa(uid, "downloadCategoryItems") {
                downloadCategoryItems(uid)
            }

            ejecutarEtapa(uid, "downloadMedia") {
                downloadMedia(
                    uid = uid,
                    syncDialog = syncDialog
                )
            }

            sessionManager.setLastSyncAt(System.currentTimeMillis())

            Log.d(TAG, "downloadAll finalizado")

        } catch (e: CancellationException) {
            throw e

        } catch (e: Exception) {
            Log.e(TAG, "Error en downloadAll", e)
            throw e
        }
    }


    private suspend fun downloadProfile(uid: String) {

        //downloadProfile(uid) lee users/{uid} en Firestore.
        // Si encuentra displayName, lo guarda en SessionManager, para que aparezca
        // “¡Hola, nombre!” aunque sea un dispositivo nuevo.
        val doc =
            firestore
                .collection("users")
                .document(uid)
                .get()
                .await()

        val displayName = doc.getString("displayName")

        if (!displayName.isNullOrBlank()) {
            sessionManager.setDisplayName(displayName)
        }

        Log.d(TAG, "Perfil descargado")
    }

    private suspend fun downloadCategories(uid: String) {

//        downloadCategories(uid) lee users/{uid}/categories.
        //        Por cada documento crea un CategoryEntity y lo guarda en Room con upsert().
        //        Eso reconstruye las listas/categorías en el dispositivo.

        val snapshot =
            firestore
                .collection("users")
                .document(uid)
                .collection("categories")
                //.whereEqualTo("isDeleted", false)
                .get()
                .await()

        snapshot.documents.forEach { doc ->

            val category =
                CategoryEntity(
                    categoryId = doc.getString("categoryId") ?: doc.id,
                    name = doc.getString("name") ?: "",
                    orderIndex = (doc.getLong("orderIndex") ?: 0L).toInt(),
                    createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis(),
                    updatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis(),
                    packId = doc.getString("packId") ?: "user",
                    isSystem = doc.getBoolean("isSystem") ?: false,
                    isDeleted = doc.getBoolean("isDeleted") ?: false,
                    ownerUserId = uid
                )

            db.categoryDao().upsert(category)
        }

        Log.d(TAG, "Categorías descargadas: ${snapshot.size()}")
    }

    private suspend fun downloadCategoryItems(uid: String) {

    //    downloadCategoryItems(uid) lee users/{uid}/category_items.
        //    Por cada documento crea un CategoryItemEntity. Esto reconstruye qué elementos
        //    hay dentro de cada lista/categoría.

        val snapshot =
            firestore
                .collection("users")
                .document(uid)
                .collection("category_items")
            //    .whereEqualTo("isDeleted", false)
                .get()
                .await()

        snapshot.documents.forEach { doc ->

            val item =
                CategoryItemEntity(
                    placementId = doc.getString("placementId") ?: doc.id,
                    categoryId = doc.getString("categoryId") ?: "",
                    itemKey = doc.getString("itemKey") ?: "",
                    orderIndex = (doc.getLong("orderIndex") ?: 0L).toInt(),
                    createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis(),
                    updatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis(),
                    isDeleted = doc.getBoolean("isDeleted") ?: false,
                    ownerUserId = uid
                )

            db.categoryDao().insertCategoryItem(item)
        }

        Log.d(TAG, "CategoryItems descargados: ${snapshot.size()}")
    }


    private suspend fun downloadMedia(
        uid: String,
        syncDialog: SyncProgressDialog?
    ) {
        val snapshot = firestore
            .collection("users")
            .document(uid)
            .collection("media_items")
            .get()
            .await()

        val total = snapshot.size()

        snapshot.documents.forEachIndexed { index, doc ->
            currentCoroutineContext().ensureActive()

            val mediaId = doc.getString("mediaId") ?: doc.id
            val displayName = doc.getString("displayName") ?: ""
            val mediaType = doc.getString("mediaType") ?: "image"
            val storagePath = doc.getString("storagePath") ?: ""
            val contentHash = doc.getString("contentHash") ?: ""

            syncDialog?.updateProgress(
                current = index,
                total = total,
                estado = "Descargando archivos",
                detalle = displayName
            )

            try {
                Log.d(
                    TAG,
                    "MEDIA_DOWNLOAD_START index=$index " +
                            "mediaId=$mediaId " +
                            "nombre=$displayName " +
                            "storagePath=$storagePath"
                )

                val localMedia = db.mediaDao().getById(mediaId)

                val localUri = if (storagePath.isNotBlank()) {
                    downloadMediaFile(
                        mediaId = mediaId,
                        displayName = displayName,
                        mediaType = mediaType,
                        storagePath = storagePath,
                        localContentHash =
                            localMedia?.contentHash.orEmpty(),
                        remoteContentHash = contentHash
                    )
                } else {
                    doc.getString("localUri") ?: ""
                }

                val media = MediaEntity(
                    mediaId = mediaId,
                    displayName = displayName,
                    localUri = localUri,
                    mediaType = mediaType,
                    createdAt = doc.getLong("createdAt")
                        ?: System.currentTimeMillis(),
                    updatedAt = doc.getLong("updatedAt")
                        ?: System.currentTimeMillis(),
                    isDeleted = doc.getBoolean("isDeleted") ?: false,
                    ownerUserId = uid,
                    storagePath = storagePath,
                    contentHash = contentHash
                )

                db.mediaDao().upsert(media)

                syncDialog?.updateProgress(
                    current = index + 1,
                    total = total,
                    estado = "Descargando archivos",
                    detalle = displayName
                )

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "SYNC_DOWNLOAD_ERROR index=$index " +
                            "mediaId=$mediaId " +
                            "nombre=$displayName " +
                            "storagePath=$storagePath",
                    e
                )

                registrarDiagnostico(
                    uid = uid,
                    etapa = "downloadMedia_item",
                    error = e,
                    elemento = "$displayName | mediaId=$mediaId | " +
                            "storagePath=$storagePath"
                )

                throw e
            }
        }

        Log.d(TAG, "Media descargados: ${snapshot.size()}")
    }


    private suspend fun downloadMediaFile(
        mediaId: String,
        displayName: String,
        mediaType: String,
        storagePath: String,
        localContentHash: String,
        remoteContentHash: String
    ): String {
        // downloadMedia() le dice sid escargar o no.

        val dir = File(context.filesDir, "media")

        if (!dir.exists()) {
            dir.mkdirs()
        }

        val extension =
            if (mediaType == "video") {
                "mp4"
            } else {
                "jpg"
            }

        val file = File(dir, "$mediaId.$extension")

        if (
            file.exists() &&
            localContentHash == remoteContentHash
        ) {

            Log.d(TAG, "Media sin cambios. No se descarga: $displayName")
            return Uri.fromFile(file).toString()
        }

        if (file.exists()) {
            Log.d(TAG, "Media modificada. Descargando nueva versión: $displayName")

        } else {
            Log.d(TAG, "Media nueva. Descargando: $displayName")
        }

        storage
            .reference
            .child(storagePath)
            .getFile(file)
            .await()

        Log.d(TAG, "Archivo descargado: $storagePath -> ${file.absolutePath}")

        return Uri.fromFile(file).toString()
    }



    private suspend fun verificarMediaLocal(
        userId: String
    ) {

        // verificarMediaLocal() revisa todos los registros de media en la base de datos local y
        // verifica si los archivos correspondientes existen en el almacenamiento local.
        // Cuenta cuántos archivos existen y cuántos faltan, y registra advertencias para los archivos faltantes.

       // val mediaItems = db.mediaDao().getAllMediaForSync(userId)
        val mediaItems = db.mediaDao().getMediaForUpload(userId) //verifica los archivos que deberían existir localmente

        var existentes = 0
        var faltantes = 0

        mediaItems.forEach { media ->

            val uri =
                Uri.parse(media.localUri)

            val file =
                File(uri.path ?: "")

            if (file.exists()) {
                existentes++
            } else {
                faltantes++

                Log.w(
                    TAG,
                    "Falta archivo mediaId=${media.mediaId} nombre=${media.displayName} uri=${media.localUri}"
                )
            }
        }

        Log.d(
            TAG,
            "Verificación media local: total=${mediaItems.size}, existentes=$existentes, faltantes=$faltantes"
        )
    }


    private suspend fun <T> ejecutarEtapa(
        uid: String,
        nombre: String,
        accion: suspend () -> T
    ): T {
        Log.d(TAG, "SYNC_START etapa=$nombre")

        try {
            val resultado = accion()
            Log.d(TAG, "SYNC_OK etapa=$nombre")
            return resultado

        } catch (e: CancellationException) {
            throw e

        } catch (e: Exception) {
            Log.e(TAG, "SYNC_ERROR etapa=$nombre", e)

            registrarDiagnostico(
                uid = uid,
                etapa = nombre,
                error = e
            )

            throw e
        }
    }



    private suspend fun registrarDiagnostico(
        uid: String,
        etapa: String,
        error: Throwable,
        elemento: String? = null
    ) {
        val fecha = System.currentTimeMillis()

        val stackTrace = StringWriter().also {
            error.printStackTrace(PrintWriter(it))
        }.toString()

        val storageError = error as? StorageException
        val firebaseError = error as? FirebaseException

        // StorageException sí expone errorCode.
        // FirebaseException, de forma general, no tiene esa propiedad.
        val codigoFirebase = when (firebaseError) {
            is StorageException -> firebaseError.errorCode.toString()
            else -> "N/A"
        }

        val fechaFormateada = SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(Date(fecha))

        val diagnostico: Map<String, Any> = mapOf(
            "timestamp" to fecha,
            "fecha" to fechaFormateada,
            "etapa" to etapa,
            "elemento" to (elemento ?: ""),
            "tipoError" to error.javaClass.name,
            "mensaje" to (error.message ?: "Sin mensaje"),
            "firebaseCode" to codigoFirebase,
            "storageErrorCode" to (storageError?.errorCode ?: -1),
            "httpResultCode" to (storageError?.httpResultCode ?: -1),
            "stackTrace" to stackTrace.take(30000)
        )

        // 1. Guardar primero el diagnóstico localmente.
        // Esto permite compartir el archivo aunque falle Firebase.
        val archivo = try {
            val directorio = File(
                context.filesDir,
                "sync_diagnostics"
            )

            if (!directorio.exists() && !directorio.mkdirs()) {
                throw IOException(
                    "No se pudo crear el directorio de diagnósticos"
                )
            }

            val nombre = "BiCom_error_sync_$fecha.txt"
            val nuevoArchivo = File(directorio, nombre)

            nuevoArchivo.writeText(
                """
            ==========================================
            DIAGNÓSTICO DE SINCRONIZACIÓN BICOM
            ==========================================

            Fecha: $fechaFormateada
            UID: $uid
            Etapa: $etapa
            Elemento: ${elemento ?: "No especificado"}

            Tipo de error: ${error.javaClass.name}
            Mensaje: ${error.message ?: "Sin mensaje"}

            Código Firebase/Storage: $codigoFirebase
            Código Storage: ${storageError?.errorCode ?: "N/A"}
            Código HTTP: ${storageError?.httpResultCode ?: "N/A"}

            ==========================================
            STACK TRACE COMPLETO
            ==========================================

            $stackTrace
            """.trimIndent()
            )

            ultimoArchivoDiagnostico = nuevoArchivo

            Log.d(
                TAG,
                "Diagnóstico guardado en ${nuevoArchivo.absolutePath}"
            )

            nuevoArchivo

        } catch (localError: Exception) {
            Log.e(
                TAG,
                "No se pudo guardar el archivo de diagnóstico",
                localError
            )

            null
        }

        // 2. Intentar enviar el diagnóstico a Firestore.
        // Si falla, el archivo local sigue disponible.
        try {
            firestore.collection("users")
                .document(uid)
                .collection("sync_errors")
                .add(diagnostico)
                .await()

            Log.d(TAG, "Diagnóstico enviado a Firestore")

        } catch (remoteError: Exception) {
            Log.e(
                TAG,
                "No se pudo enviar el diagnóstico a Firebase. " +
                        "El archivo local se conserva: ${archivo?.absolutePath}",
                remoteError
            )
        }
    }

    private var ultimoArchivoDiagnostico: File? = null

    fun obtenerUltimoArchivoDiagnostico(): File? {
        return ultimoArchivoDiagnostico?.takeIf { it.exists() }
    }


    private data class RemoteMediaInfo(
        val contentHash: String,
        val storagePath: String,
        val updatedAt: Long
    )


    companion object {
        private const val TAG =
            "CLOUD_SYNC"
    }
}