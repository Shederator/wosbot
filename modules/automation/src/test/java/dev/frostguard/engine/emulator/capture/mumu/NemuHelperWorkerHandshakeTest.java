package dev.frostguard.engine.emulator.capture.mumu;

import org.junit.jupiter.api.Test;

import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class NemuHelperWorkerHandshakeTest {

    @Test
    void announcementRoundTripsPortAndToken() {
        NemuHelperWorker.Announcement announcement = new NemuHelperWorker.Announcement(50123, -42L);
        assertEquals(announcement, NemuHelperWorker.Announcement.parse(announcement.line()));
    }

    @Test
    void rejectsAnnouncementsWithoutAValidToken() {
        assertNull(NemuHelperWorker.Announcement.parse(null));
        assertNull(NemuHelperWorker.Announcement.parse("PORT 50123"));
        assertNull(NemuHelperWorker.Announcement.parse("PORT 50123 token"));
        assertNull(NemuHelperWorker.Announcement.parse("native stdout noise"));
    }

    @Test
    void acceptsOnlyTheClientThatPresentsTheToken() throws Exception {
        long token = 0x5eed_c0de_1234L;
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            CompletableFuture<Socket> accepted = CompletableFuture.supplyAsync(() -> {
                try {
                    return NemuHelperWorker.acceptAuthenticated(server, token, 5_000);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
            try (Socket intruder = connect(server, token + 1);
                 Socket parent = connect(server, token);
                 Socket helperSide = accepted.get(5, TimeUnit.SECONDS)) {
                assertNotNull(helperSide);
                helperSide.getOutputStream().write(7);
                helperSide.getOutputStream().flush();
                assertEquals(7, parent.getInputStream().read(), "The authenticated socket must be the parent's");
                intruder.setSoTimeout(2_000);
                assertEquals(-1, intruder.getInputStream().read(), "The unauthenticated client must be closed");
            }
        }
    }

    @Test
    void returnsNothingWhenNoClientAuthenticatesInTime() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            assertNull(NemuHelperWorker.acceptAuthenticated(server, 1L, 200));
        }
    }

    private static Socket connect(ServerSocket server, long token) throws Exception {
        Socket socket = new Socket(InetAddress.getByName("127.0.0.1"), server.getLocalPort());
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        out.writeLong(token);
        out.flush();
        return socket;
    }
}
