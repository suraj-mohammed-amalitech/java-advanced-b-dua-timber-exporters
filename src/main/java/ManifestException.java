import java.nio.file.Path;

/**
 * Thrown when a manifest file cannot be parsed or contains invalid data.
 */
public class ManifestException extends Exception {

    private static final long serialVersionUID = 1L;

    private final transient Path file;
    private final int lineNumber;

    public ManifestException(Path file, int lineNumber, String message) {
        super("Error in " + file + " at line " + lineNumber + ": " + message);
        this.file = file;
        this.lineNumber = lineNumber;
    }

    public ManifestException(Path file, int lineNumber, String message, Throwable cause) {
        super("Error in " + file + " at line " + lineNumber + ": " + message, cause);
        this.file = file;
        this.lineNumber = lineNumber;
    }

    public Path getFile() {
        return file;
    }

    public int getLineNumber() {
        return lineNumber;
    }
}
