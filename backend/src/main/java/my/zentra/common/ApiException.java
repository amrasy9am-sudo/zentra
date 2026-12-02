package my.zentra.common;

public class ApiException extends RuntimeException {
    private final int status;

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    public static ApiException notFound(String what) {
        return new ApiException(404, what + " was not found.");
    }

    public static ApiException forbidden() {
        return new ApiException(403, "You do not have access to this.");
    }

    public static ApiException bad(String message) {
        return new ApiException(400, message);
    }
}
