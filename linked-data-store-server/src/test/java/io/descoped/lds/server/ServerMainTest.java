package io.descoped.lds.server;

import io.reactivex.rxjava3.schedulers.Schedulers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * {@link Server#main()} as the image runs it: it reads the configuration of the process, its system properties
 * among it, starts LDS and keeps it running until its thread is interrupted, which the shutdown hook does when the
 * process is asked to end. The hook it gives the JVM of the tests is left there, and finds the thread ended.
 */
class ServerMainTest {

    @AfterEach
    void restore() {
        System.clearProperty("http.host");
        System.clearProperty("http.port");
        Schedulers.start(); // the stop of the process shut them down
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static int ping(HttpClient client, int port) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ping"))
                    .timeout(Duration.ofSeconds(2))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException _) {
            return -1; // not listening yet
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    @Test
    void mainStartsLdsOnThePortOfASystemPropertyAndStopsWhenItsThreadIsInterrupted() throws Exception {
        int port = freePort();
        System.setProperty("http.host", "127.0.0.1");
        System.setProperty("http.port", String.valueOf(port));
        Thread running = Thread.ofPlatform().name("lds-main-test").start(Server::main);
        try (HttpClient client = HttpClient.newHttpClient()) {
            await("LDS answering /ping on the port of the system property").atMost(Duration.ofSeconds(30))
                    .pollInterval(Duration.ofMillis(100))
                    .until(() -> ping(client, port) == 200);

            running.interrupt(); // as the shutdown hook does
            running.join(Duration.ofSeconds(60));

            assertThat(running.isAlive()).as("main ended").isFalse();
            assertThat(ping(client, port)).as("nothing listens on the port").isEqualTo(-1);
        } finally {
            running.interrupt();
            running.join(Duration.ofSeconds(60));
        }
    }
}
