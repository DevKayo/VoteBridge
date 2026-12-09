package dev.devkayo.votebridge.common.site;

import java.io.IOException;

public class SiteException extends IOException {

    private static final long serialVersionUID = 1L;

    private final int status;

    public SiteException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    /** True when the API key is wrong or revoked. */
    public boolean rejected() {
        return status == 401 || status == 403;
    }
}
