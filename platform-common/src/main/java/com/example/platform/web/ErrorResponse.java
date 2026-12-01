package com.example.platform.web;

/** Every error any service returns has this shape. field is null when no single field is at fault. */
public record ErrorResponse(String code, String message, String field) {
}
