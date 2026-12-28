package lab.tvmedia;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class MetadataRulesTest {
    @Test public void mediaStoreKeysCombineVolumeAndId() {
        assertEquals("external:42", MetadataRules.mediaStoreKey("external", 42L));
        assertEquals("5:7", MetadataRules.mediaStoreKey("5", 7L));
        assertThrows(IllegalArgumentException.class, () -> MetadataRules.mediaStoreKey(null, 1L));
        assertThrows(IllegalArgumentException.class, () -> MetadataRules.mediaStoreKey("external", 0L));
    }

    @Test public void locationKeysFollowUriShape() {
        assertEquals("external:123",
                MetadataRules.keyForLocation("content://media/external/images/media/123"));
        assertEquals("external:123",
                MetadataRules.keyForLocation("content://media/external/video/media/123"));
        assertEquals("5:9", MetadataRules.keyForLocation("content://media/5/images/media/9?limit=1"));
        assertEquals("tree:primary:photos/a.jpg",
                MetadataRules.keyForLocation("content://x.documentstree.fileprovider/document/primary%3Aphotos%2Fa.jpg"));
        assertEquals("tree:primary:a.jpg",
                MetadataRules.keyForLocation("content://x/document/primary%3Aa.jpg#frag"));
        assertNull(MetadataRules.keyForLocation("content://media/external/images/media"));
        assertNull(MetadataRules.keyForLocation(null));
        assertEquals("loc:file:///sdcard/x.jpg", MetadataRules.keyForLocation("file:///sdcard/x.jpg"));
    }

    @Test public void renameKeepsParentPathAndSwapsLastSegment() {
        assertEquals("tree:primary:photos/new.jpg",
                MetadataRules.treeKeyAfterRename("primary:photos/old.jpg", "new.jpg"));
        assertEquals("tree:new.jpg", MetadataRules.treeKeyAfterRename("old.jpg", "new.jpg"));
        assertThrows(IllegalArgumentException.class,
                () -> MetadataRules.treeKeyAfterRename("a/b", ""));
    }

    @Test public void likePatternEscapesWildcardsAndTrims() {
        assertEquals("%100\\%photo%", MetadataRules.searchPattern(" 100%photo "));
        assertEquals("%a\\_b\\\\c%", MetadataRules.searchPattern("a_b\\c"));
        assertNull(MetadataRules.searchPattern("   "));
        assertNull(MetadataRules.searchPattern(null));
    }

    @Test public void decoderHandlesPercentColonSlashAndSpace() {
        assertEquals("primary:相册/IMG 1.jpg",
                MetadataRules.decodeDocumentId("primary%3A相册/IMG%201.jpg"));
        assertEquals("a:b/c", MetadataRules.decodeDocumentId("a%3Ab%2Fc"));
        assertEquals("100%ok", MetadataRules.decodeDocumentId("100%25ok"));
    }

    @Test public void resumableRequiresMinimumProgressAndNotNearlyFinished() {
        assertFalse(MetadataRules.isResumable(2_999, 60_000));
        assertTrue(MetadataRules.isResumable(3_000, 60_000));
        assertTrue(MetadataRules.isResumable(56_999, 60_000));
        assertFalse(MetadataRules.isResumable(57_000, 60_000));
        assertTrue(MetadataRules.isResumable(10_000, 0));
        assertFalse(MetadataRules.isResumable(0, 10_000));
    }
}
