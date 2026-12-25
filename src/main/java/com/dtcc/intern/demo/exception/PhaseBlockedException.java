package com.dtcc.intern.demo.exception;

/** A phase cannot proceed because required earlier processing or input confirmation is missing (HTTP 409). */
public class PhaseBlockedException extends RuntimeException {

    public PhaseBlockedException(String message) {
        super(message);
    }
}
