package com.dtcc.intern.demo.exception;

/** A requested order, confirmation, snapshot or other record does not exist (HTTP 404). */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
