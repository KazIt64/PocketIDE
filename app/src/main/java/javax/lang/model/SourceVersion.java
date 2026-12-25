package javax.lang.model;

/**
 * Minimal Android stand-in for the JDK's {@code javax.lang.model.SourceVersion}.
 *
 * Android's runtime does not ship the {@code java.compiler} module, but ECJ's
 * batch {@code FileSystem} static initializer calls {@code SourceVersion.valueOf}
 * (for its JRT detection) even when annotation processing is disabled. This
 * enum only needs the release constants so that lookup succeeds and returns
 * non-null. The real JDK type wins on a desktop JVM.
 */
public enum SourceVersion {
    RELEASE_0,
    RELEASE_1,
    RELEASE_2,
    RELEASE_3,
    RELEASE_4,
    RELEASE_5,
    RELEASE_6,
    RELEASE_7,
    RELEASE_8,
    RELEASE_9,
    RELEASE_10,
    RELEASE_11,
    RELEASE_12,
    RELEASE_13,
    RELEASE_14,
    RELEASE_15,
    RELEASE_16,
    RELEASE_17;

    public static SourceVersion latest() {
        return RELEASE_17;
    }
}
