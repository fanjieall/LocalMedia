package lab.tvmedia;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class BrowserRulesTest {
    @Test public void foldersPrecedeMixedMediaAndEachGroupUsesNewestModificationFirst() {
        MediaEntry oldestFolder = entry("folder-old", MediaEntry.Kind.DIRECTORY, 10L);
        MediaEntry newestFolder = entry("folder-new", MediaEntry.Kind.DIRECTORY, 20L);
        MediaEntry image = entry("image", MediaEntry.Kind.IMAGE, 90L);
        MediaEntry video = entry("video", MediaEntry.Kind.VIDEO, 100L);
        List<MediaEntry> input = new ArrayList<>(Arrays.asList(image, oldestFolder, video, newestFolder));
        assertEquals(Arrays.asList(newestFolder, oldestFolder, video, image), BrowserRules.sorted(input));
        assertEquals(Arrays.asList(image, oldestFolder, video, newestFolder), input);
    }

    @Test public void missingModificationTimesSortLastWithinTheirOwnGroup() {
        MediaEntry unknownFolder = entry("folder", MediaEntry.Kind.DIRECTORY, null);
        MediaEntry knownFolder = entry("folder-known", MediaEntry.Kind.DIRECTORY, 1L);
        MediaEntry unknownImage = entry("image-unknown", MediaEntry.Kind.IMAGE, null);
        MediaEntry knownImage = entry("image-known", MediaEntry.Kind.IMAGE, 2L);
        assertEquals(Arrays.asList(knownFolder, unknownFolder, knownImage, unknownImage),
                BrowserRules.sorted(Arrays.asList(unknownImage, knownImage, unknownFolder, knownFolder)));
    }

    @Test public void equalTimesUseDeterministicNamesThenLocations() {
        MediaEntry first = new MediaEntry("uri-1", "Photo", MediaEntry.Kind.IMAGE, 2L);
        MediaEntry second = new MediaEntry("uri-2", "Photo", MediaEntry.Kind.IMAGE, 2L);
        MediaEntry lowerCase = new MediaEntry("uri-0", "photo", MediaEntry.Kind.IMAGE, 2L);
        MediaEntry last = entry("Zoo", MediaEntry.Kind.IMAGE, 2L);
        assertEquals(Arrays.asList(first, second, lowerCase, last),
                BrowserRules.sorted(Arrays.asList(last, lowerCase, second, first)));
    }

    @Test public void nonpositiveTimesRemainUnknown() {
        assertNull(entry("zero", MediaEntry.Kind.IMAGE, 0L).modifiedMillis);
        assertNull(entry("negative", MediaEntry.Kind.DIRECTORY, -1L).modifiedMillis);
        assertEquals(Long.valueOf(1), entry("valid", MediaEntry.Kind.IMAGE, 1L).modifiedMillis);
    }

    @Test public void imageMimeContractDoesNotBroadenToOtherImageFormatsOrExtensions() {
        assertTrue(BrowserRules.isImageMime("image/jpeg"));
        assertTrue(BrowserRules.isImageMime("IMAGE/PNG"));
        for (String rejected : Arrays.asList(null, "image/jpg", "image/gif", "image/webp",
                "photo.jpg", "image/jpeg; charset=utf-8", " image/png", "video/mp4")) {
            assertFalse(String.valueOf(rejected), BrowserRules.isImageMime(rejected));
        }
    }

    @Test public void validRelativePathsHaveOneTrailingSeparator() {
        assertEquals("", BrowserRules.normalizedDirectory(null));
        assertEquals("", BrowserRules.normalizedDirectory(""));
        assertEquals("Pictures/Holiday/", BrowserRules.normalizedDirectory("Pictures/Holiday"));
        assertEquals("Pictures/Holiday/", BrowserRules.normalizedDirectory("Pictures/Holiday/"));
        assertEquals("相册/冬天/", BrowserRules.normalizedDirectory("相册/冬天"));
    }

    @Test public void traversalAndAbsolutePathsAreRejectedRatherThanNormalizedIntoAccess() {
        for (String path : Arrays.asList("/Pictures/", "Pictures\\Holiday", ".", "..",
                "Pictures/../Private/", "Pictures/./Holiday/")) {
            assertThrows(path, IllegalArgumentException.class, () -> BrowserRules.normalizedDirectory(path));
        }
    }

    @Test public void manualImageNavigationStopsAtBothEnds() {
        assertEquals(0, BrowserRules.imageIndex(0, -1, 3, false));
        assertEquals(2, BrowserRules.imageIndex(2, 1, 3, false));
        assertEquals(1, BrowserRules.imageIndex(0, 1, 3, false));
        assertEquals(1, BrowserRules.imageIndex(2, -1, 3, false));
    }

    @Test public void slideshowLoopsAtBothEndsAndSingleImageStaysAtZero() {
        assertEquals(0, BrowserRules.imageIndex(2, 1, 3, true));
        assertEquals(2, BrowserRules.imageIndex(0, -1, 3, true));
        assertEquals(0, BrowserRules.imageIndex(0, 1, 1, true));
        assertEquals(0, BrowserRules.imageIndex(0, -1, 1, false));
        assertEquals(-1, BrowserRules.imageIndex(0, 1, 0, true));
        assertEquals(-1, BrowserRules.imageIndex(0, 1, 0, false));
        assertEquals(5000L, BrowserRules.SLIDESHOW_DELAY_MILLIS);
    }

    @Test public void imageIndexExposesOnlyDirectImagesAndUniqueDirectFolders() {
        MediaEntry rootImage = entry("root.jpg", MediaEntry.Kind.IMAGE, 10L);
        MediaEntry direct = entry("direct.png", MediaEntry.Kind.IMAGE, 20L);
        MediaEntry nested = entry("nested.jpg", MediaEntry.Kind.IMAGE, 30L);
        ImageIndex index = new ImageIndex(Arrays.asList(new ImageIndex.Row("", rootImage),
                new ImageIndex.Row("Pictures/", direct), new ImageIndex.Row("Pictures/Holiday/", nested),
                new ImageIndex.Row("Pictures/Holiday/More/", entry("deep.png", MediaEntry.Kind.IMAGE, 40L)),
                new ImageIndex.Row("PicturesOther/", entry("unrelated.png", MediaEntry.Kind.IMAGE, 50L))));
        assertEquals(Arrays.asList("Pictures/", "PicturesOther/", "root.jpg"), locations(index.children("")));
        assertEquals(Arrays.asList("Pictures/Holiday/", "direct.png"), locations(index.children("Pictures/")));
        assertEquals(Arrays.asList("Pictures/Holiday/More/", "nested.jpg"), locations(index.children("Pictures/Holiday/")));
        assertNull(index.children("Pictures/").get(0).modifiedMillis);
        assertEquals(MediaEntry.Kind.DIRECTORY, index.children("Pictures/").get(0).kind);
    }

    @Test public void indexCopiesInputAndEmptyDirectoriesAreNotInvented() {
        List<ImageIndex.Row> rows = new ArrayList<>();
        rows.add(new ImageIndex.Row("Pictures/", entry("photo", MediaEntry.Kind.IMAGE, 1L)));
        ImageIndex index = new ImageIndex(rows);
        rows.clear();
        assertEquals(Collections.singletonList("photo"), locations(index.children("Pictures/")));
        assertTrue(index.children("Missing/").isEmpty());
        assertTrue(new ImageIndex(Collections.emptyList()).children("").isEmpty());
    }

    @Test public void videoMimeContractAcceptsVideoTypesOnly() {
        assertTrue(BrowserRules.isVideoMime("video/mp4"));
        assertTrue(BrowserRules.isVideoMime("VIDEO/MKV"));
        for (String rejected : Arrays.asList(null, "", "video", "image/jpeg", "image/png",
                "application/mp4", "mp4", " video/mp4")) {
            assertFalse(String.valueOf(rejected), BrowserRules.isVideoMime(rejected));
        }
    }

    @Test public void videoSeekClampsToZeroAndDurationWithTenSecondStep() {
        assertEquals(10000L, BrowserRules.VIDEO_SEEK_STEP_MILLIS);
        assertEquals(0L, BrowserRules.seekTarget(5000L, -10000L, 60000L));
        assertEquals(60000L, BrowserRules.seekTarget(55000L, 10000L, 60000L));
        assertEquals(30000L, BrowserRules.seekTarget(20000L, 10000L, 60000L));
        assertEquals(15000L, BrowserRules.seekTarget(5000L, 10000L, 0L));
        assertEquals(0L, BrowserRules.seekTarget(5000L, -10000L, -1L));
    }

    @Test public void videoControlsAutoHideAfterFiveSeconds() {
        assertEquals(5000L, BrowserRules.VIDEO_CONTROLS_AUTO_HIDE_MILLIS);
    }

    @Test public void videoTimeFormattingHandlesMinutesHoursAndUnknown() {
        assertEquals("--:--", BrowserRules.formatTime(-1L));
        assertEquals("00:00", BrowserRules.formatTime(0L));
        assertEquals("00:59", BrowserRules.formatTime(59999L));
        assertEquals("01:00", BrowserRules.formatTime(60000L));
        assertEquals("59:59", BrowserRules.formatTime(3599000L));
        assertEquals("1:00:00", BrowserRules.formatTime(3600000L));
        assertEquals("1:02:03", BrowserRules.formatTime(3723000L));
    }

    private static MediaEntry entry(String name, MediaEntry.Kind kind, Long modified) {
        return new MediaEntry(name, name, kind, modified);
    }

    private static List<String> locations(List<MediaEntry> entries) {
        return entries.stream().map(entry -> entry.location).collect(Collectors.toList());
    }
}
