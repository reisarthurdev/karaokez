package com.reisarthurdev.karaokez.ytapi;

/** Erros do YouTube traduzidos para tipos que o app conhece (as exceções do NewPipe ficam no plugin). */
public final class BackendException extends Exception {
    public enum Kind { CAPTCHA, AGE_RESTRICTED, UNAVAILABLE, OTHER }

    public final Kind kind;

    public BackendException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }
}
