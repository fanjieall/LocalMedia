package lab.tvmedia;

public final class MetadataRules {
    public static final long MIN_RESUME_MILLIS = 3000;
    public static final double MAX_RESUME_RATIO = 0.95;
    public static final String LIKE_ESCAPE = "\\";

    private MetadataRules() { }

    public static String mediaStoreKey(String volume, long mediaId) {
        if (volume == null || volume.isEmpty() || mediaId <= 0) {
            throw new IllegalArgumentException("Invalid media store id");
        }
        return volume + ":" + mediaId;
    }

    public static String treeKey(String documentId) {
        if (documentId == null || documentId.isEmpty()) {
            throw new IllegalArgumentException("Invalid document id");
        }
        return "tree:" + documentId;
    }

    public static String treeKeyAfterRename(String documentId, String newName) {
        if (documentId == null || documentId.isEmpty()) {
            throw new IllegalArgumentException("Invalid document id");
        }
        if (newName == null || newName.isEmpty()) {
            throw new IllegalArgumentException("Invalid document name");
        }
        int slash = documentId.lastIndexOf('/');
        return treeKey(slash < 0 ? newName : documentId.substring(0, slash + 1) + newName);
    }

    /** Derive the stable metadata key from a media or document URI string. */
    public static String keyForLocation(String location) {
        if (location == null || location.isEmpty()) return null;
        int documentMarker = location.indexOf("/document/");
        if (documentMarker >= 0) {
            int start = documentMarker + "/document/".length();
            String encoded = location.substring(start);
            int boundary = encoded.indexOf('?');
            int fragment = encoded.indexOf('#');
            if (fragment >= 0 && (boundary < 0 || fragment < boundary)) boundary = fragment;
            if (boundary >= 0) encoded = encoded.substring(0, boundary);
            return treeKey(decodeDocumentId(encoded));
        }
        if (location.startsWith("content://media/")) {
            String remainder = location.substring("content://media/".length());
            int query = remainder.indexOf('?');
            if (query >= 0) remainder = remainder.substring(0, query);
            String[] parts = remainder.split("/");
            if (parts.length >= 4) {
                String volume = parts[0];
                String id = parts[parts.length - 1];
                if (isDigits(id)) {
                    try {
                        return mediaStoreKey(volume, Long.parseLong(id));
                    } catch (NumberFormatException overflow) {
                        return null;
                    }
                }
            }
            return null;
        }
        return "loc:" + location;
    }

    public static String decodeDocumentId(String encoded) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < encoded.length(); index++) {
            char symbol = encoded.charAt(index);
            if (symbol == '%' && index + 2 < encoded.length()) {
                String hex = encoded.substring(index + 1, index + 3);
                if ("3A".equalsIgnoreCase(hex)) { result.append(':'); index += 2; continue; }
                if ("2F".equalsIgnoreCase(hex)) { result.append('/'); index += 2; continue; }
                if ("25".equalsIgnoreCase(hex)) { result.append('%'); index += 2; continue; }
                if ("20".equalsIgnoreCase(hex)) { result.append(' '); index += 2; continue; }
            }
            result.append(symbol);
        }
        return result.toString();
    }

    public static String escapeLike(String value) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            char symbol = value.charAt(index);
            if (symbol == '\\' || symbol == '%' || symbol == '_') result.append(LIKE_ESCAPE);
            result.append(symbol);
        }
        return result.toString();
    }

    public static String searchPattern(String query) {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) return null;
        return "%" + escapeLike(trimmed) + "%";
    }

    public static boolean isResumable(long positionMillis, long durationMillis) {
        if (positionMillis < MIN_RESUME_MILLIS) return false;
        if (durationMillis <= 0) return true;
        return positionMillis < (long) (durationMillis * MAX_RESUME_RATIO);
    }

    private static boolean isDigits(String value) {
        if (value.isEmpty()) return false;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) < '0' || value.charAt(index) > '9') return false;
        }
        return true;
    }
}
