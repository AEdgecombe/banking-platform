package com.example;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/** A fake /internal/events receiver for outbox tests, on the JDK's built-in HTTP server. */
final class StubReceiver {

    record Received(String body, String internalToken, String requestId) {
    }

    private final HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final AtomicInteger failuresLeft = new AtomicInteger();

    private StubReceiver(HttpServer server) {
        this.server = server;
    }

    static StubReceiver start() {
        try {
            var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            var stub = new StubReceiver(server);
            server.createContext("/internal/events", exchange -> {
                var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                var status = 204;
                if (stub.failuresLeft.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                    status = 503;
                } else {
                    stub.received.add(new Received(body, exchange.getRequestHeaders().getFirst("X-Internal-Token"),
                            exchange.getRequestHeaders().getFirst("X-Request-Id")));
                }
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
            });
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void stop() {
        server.stop(0);
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** The next n calls get a 503, like a service that is down. */
    void failNext(int n) {
        failuresLeft.set(n);
    }

    /** Waits up to 15 seconds for at least count matching events. */
    List<Received> awaitEvents(Predicate<Received> match, int count) {
        var deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            var matching = received.stream().filter(match).toList();
            if (matching.size() >= count) {
                return matching;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("Expected " + count + " matching events, got " + received.stream().filter(match).count()
                + " of " + received.size());
    }
}
