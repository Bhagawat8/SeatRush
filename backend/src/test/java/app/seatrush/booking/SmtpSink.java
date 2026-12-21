package app.seatrush.booking;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.*;
import java.net.ServerSocket;
import java.util.Properties;
import static java.nio.charset.StandardCharsets.UTF_8;

// One loopback-only SMTP conversation. Nothing leaves the test process.
final class SmtpSink {
    static MimeMessage receive(ServerSocket server) throws Exception {
        try (var socket = server.accept()) {
            socket.setSoTimeout(15000);
            var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), UTF_8));
            var out = new PrintWriter(socket.getOutputStream(), true, UTF_8);
            out.print("220 localhost\r\n");
            out.flush();
            var message = new StringBuilder();
            for (String line; (line = in.readLine()) != null;) {
                if (line.equals("QUIT")) {
                    out.print("221 bye\r\n");
                    out.flush();
                    break;
                }
                if (line.equals("DATA")) {
                    out.print("354 continue\r\n");
                    out.flush();
                    while ((line = in.readLine()) != null && !line.equals(".")) {
                        message.append(line).append("\r\n");
                    }
                }
                out.print("250 OK\r\n");
                out.flush();
            }
            return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(message.toString().getBytes(UTF_8)));
        }
    }
}
