package org.videolan.libvlc.interfaces

interface IMedia {
    class Stats(val displayedPictures: Int = 0, val decodedAudio: Int = 0)
    class Track(val type: Int, val id: Int, val language: String?, val description: String?) {
        object Type { const val Audio = 0; const val Video = 1; const val Text = 2 }
    }
}
