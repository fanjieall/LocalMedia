package lab.tvmedia;

public final class MediaEntry {
    public enum Kind { DIRECTORY, IMAGE, VIDEO }

    public final String location;
    public final String name;
    public final Kind kind;
    public final Long modifiedMillis;
    public final Long durationMillis;

    public MediaEntry(String location, String name, Kind kind, Long modifiedMillis) {
        this(location, name, kind, modifiedMillis, null);
    }

    public MediaEntry(String location, String name, Kind kind, Long modifiedMillis, Long durationMillis) {
        this.location = location;
        this.name = name;
        this.kind = kind;
        this.modifiedMillis = modifiedMillis != null && modifiedMillis > 0 ? modifiedMillis : null;
        this.durationMillis = durationMillis != null && durationMillis > 0 ? durationMillis : null;
    }
}
