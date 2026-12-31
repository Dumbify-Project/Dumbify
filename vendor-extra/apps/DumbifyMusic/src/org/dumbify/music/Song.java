package org.dumbify.music;

import android.net.Uri;

/** One piece of music on the phone. @param id 0 for a file another app handed over. @param length in milliseconds. @param where its place among the phone's files */
record Song(long id, Uri uri, String title, String artist, String album, long albumId, String albumArtist, int disc, int track, long length, long added, int year, String where) {}
