package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("artSie", appName)
  }

  @Test
  fun `resolvePlayableDownloadedTrack uses savedUri for private and public MP4 downloads`() {
    val tempFile = java.io.File.createTempFile("offline_vid_test", ".mp4")
    tempFile.writeBytes(ByteArray(128) { 1 })
    try {
      val onlineTrack = com.example.data.model.Track(
        id = "ytm_vid123",
        title = "Midnight Video",
        artist = "Test Artist",
        uri = "ytm://play/vid123",
        fileName = "Midnight Video.opus",
        sourceType = com.example.data.model.SourceType.STREAMING,
        codec = com.example.data.model.AudioCodec.OPUS
      )
      val privateTask = com.example.data.model.DownloadTask(
        id = "task_private",
        trackId = onlineTrack.id,
        title = onlineTrack.title,
        artist = onlineTrack.artist,
        albumArtist = onlineTrack.albumArtist,
        album = onlineTrack.album,
        sourceUri = onlineTrack.uri,
        destinationPath = "Offline Videos/Midnight Video.mp4",
        status = com.example.data.model.DownloadStatus.COMPLETED,
        progressPercent = 100
      )
      val privateMeta = com.example.data.repository.DownloadTaskMeta(
        taskId = privateTask.id,
        track = onlineTrack,
        isVideo = true,
        savedUri = android.net.Uri.fromFile(tempFile).toString(),
        progressPercent = 100
      )
      val resolvedPrivate = com.example.ui.screens.resolvePlayableDownloadedTrack(
        task = privateTask,
        knownTracks = listOf(onlineTrack),
        meta = privateMeta
      )
      org.junit.Assert.assertEquals(android.net.Uri.fromFile(tempFile).toString(), resolvedPrivate.uri)
      org.junit.Assert.assertEquals(com.example.data.model.SourceType.LOCAL, resolvedPrivate.sourceType)
      org.junit.Assert.assertTrue(resolvedPrivate.hasDirectVideoContainer)
      org.junit.Assert.assertTrue(resolvedPrivate.canPlayVideoMode)
      org.junit.Assert.assertEquals("dlv_vid123", resolvedPrivate.id)

      val publicTask = privateTask.copy(
        id = "task_public",
        destinationPath = "Movies/artSie/Test Artist/Midnight Video.mp4"
      )
      val publicUri = "content://media/external/video/media/901"
      val publicMeta = privateMeta.copy(taskId = publicTask.id, savedUri = publicUri)
      val resolvedPublic = com.example.ui.screens.resolvePlayableDownloadedTrack(
        task = publicTask,
        knownTracks = listOf(onlineTrack),
        meta = publicMeta
      )
      org.junit.Assert.assertEquals(publicUri, resolvedPublic.uri)
      org.junit.Assert.assertEquals(publicUri, resolvedPublic.videoStreamUrl)
      org.junit.Assert.assertEquals(com.example.data.model.SourceType.LOCAL, resolvedPublic.sourceType)
      org.junit.Assert.assertTrue(resolvedPublic.hasDirectVideoContainer)
      org.junit.Assert.assertTrue(resolvedPublic.canPlayVideoMode)
    } finally {
      tempFile.delete()
    }
  }
}
