package com.example.platform.events;

/** The event types services exchange. Payload shapes are the records in this package. */
public final class EventTypes {

    /** payload: {@link AccountOpened} */
    public static final String ACCOUNT_OPENED = "ACCOUNT_OPENED";
    /** payload: {@link TransactionRecorded} */
    public static final String TRANSACTION_RECORDED = "TRANSACTION_RECORDED";

    private EventTypes() {
    }
}
