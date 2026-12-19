package dev.violet.music.core.media

import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn

fun observeAudioChanges(context: Context) = callbackFlow {
    val resolver = context.contentResolver
    val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) {
            trySend(Unit)
        }
    }
    val collections = buildSet {
        add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        if (Build.VERSION.SDK_INT >= 29) {
            for (volume in MediaStore.getExternalVolumeNames(context)) {
                add(MediaStore.Audio.Media.getContentUri(volume))
            }
        }
    }
    try {
        for (uri in collections) resolver.registerContentObserver(uri, true, observer)
        awaitClose()
    } finally {
        resolver.unregisterContentObserver(observer)
    }
}.conflate().flowOn(Dispatchers.IO)
