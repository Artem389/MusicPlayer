package com.artem389.musicplayer.data;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WaveGeneratorTest {
    @Test
    public void returnsEveryTrackOnce() {
        List<Track> tracks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            tracks.add(track(i + 1, "Artist " + i, "Track " + i));
        }
        List<Track> result = WaveGenerator.generate(
                tracks,
                null,
                Collections.<Long>emptySet(),
                Collections.<Long>emptyList(),
                50,
                new Random(1)
        );
        assertEquals(12, result.size());
        Set<Long> ids = new HashSet<>();
        for (Track track : result) {
            assertTrue(ids.add(track.id));
        }
    }

    @Test
    public void excludedAndDislikedTracksNeverComeBack() {
        List<Track> tracks = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            tracks.add(track(i, "Artist " + i, "Track " + i));
        }
        tracks.get(0).waveExcluded = true;
        Set<Long> excluded = new HashSet<>();
        excluded.add(2L);
        List<Track> result = WaveGenerator.generate(
                tracks,
                null,
                excluded,
                Collections.<Long>emptyList(),
                50,
                new Random(2)
        );
        Set<Long> ids = new HashSet<>();
        for (Track track : result) {
            ids.add(track.id);
        }
        assertFalse(ids.contains(1L));
        assertFalse(ids.contains(2L));
        assertTrue(ids.contains(3L));
    }

    @Test
    public void skippedTrackRestsButReturnsAfterHeard() {
        List<Track> tracks = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            tracks.add(track(i, "Artist " + i, "Track " + i));
        }
        Track skipped = tracks.get(0);
        skipped.lastSkippedAt = System.currentTimeMillis();
        List<Track> rested = WaveGenerator.generate(
                tracks,
                null,
                Collections.<Long>emptySet(),
                Collections.<Long>emptyList(),
                50,
                new Random(3)
        );
        assertEquals(5, rested.size());
        for (Track track : rested) {
            assertFalse(track.id == skipped.id);
        }

        skipped.lastHeardAt = System.currentTimeMillis() + 1L;
        List<Track> returned = WaveGenerator.generate(
                tracks,
                null,
                Collections.<Long>emptySet(),
                Collections.<Long>emptyList(),
                50,
                new Random(4)
        );
        boolean found = false;
        for (Track track : returned) {
            if (track.id == skipped.id) {
                found = true;
            }
        }
        assertTrue(found);
    }

    @Test
    public void keepsArtistLimitWhenEnoughArtists() {
        List<Track> tracks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tracks.add(track(i + 1, "Artist A", "A " + i));
            tracks.add(track(i + 7, "Artist B", "B " + i));
            tracks.add(track(i + 13, "Artist C", "C " + i));
        }
        List<Track> result = WaveGenerator.generate(
                tracks,
                null,
                Collections.<Long>emptySet(),
                Collections.<Long>emptyList(),
                6,
                new Random(5)
        );
        int[] counts = new int[3];
        for (Track track : result) {
            if (track.id <= 6) {
                counts[0]++;
            } else if (track.id <= 12) {
                counts[1]++;
            } else {
                counts[2]++;
            }
        }
        assertTrue(counts[0] <= 2);
        assertTrue(counts[1] <= 2);
        assertTrue(counts[2] <= 2);
    }

    private static Track track(long id, String artist, String title) {
        Track track = new Track();
        track.id = id;
        track.artist = artist;
        track.title = title;
        track.category = Track.CATEGORY_MUSIC;
        track.duration = 180_000L;
        return track;
    }
}
