
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public class Main {

    static final ComplaintService svc =
        new ComplaintService(new FileRepository(
            Path.of("data", "complaints.ser")
        ));

    static final String ADMIN_PW = System.getenv("ADMIN_PASSWORD");

    static final Set<String> sessions =
        ConcurrentHashMap.newKeySet();

    static final Map<Integer, Deque<Long>> hits =
        new ConcurrentHashMap<>();

    public static void main(String[] a) throws Exception {

        if (ADMIN_PW == null || ADMIN_PW.length() < 12) {
            throw new IllegalStateException(
                "Set ADMIN_PASSWORD to a private password of at least 12 characters before starting the server."
            );
        }

        int port = Integer.parseInt(
            System.getenv().getOrDefault("PORT", "8080")
        );

        HttpServer s = HttpServer.create(
            new InetSocketAddress(port), 0
        );

        s.createContext("/", Main::handle);

        s.setExecutor(Executors.newFixedThreadPool(8));

        s.start();

        System.out.println(
            "Running at http://localhost:" + port +
            " (admin password is set)"
        );
    }

    static void handle(HttpExchange x) throws IOException {

        try {

            String p = x.getRequestURI().getPath();

            if (!p.startsWith("/api/")) {
                serveStatic(x, p);
                return;
            }

            Map<String, String> q = params(x);

            // ADMIN AUTHENTICATION
            if (p.startsWith("/api/admin/")
                && !p.equals("/api/admin/login")
                && !sessions.contains(
                    String.valueOf(
                        x.getRequestHeaders().getFirst("X-Token")
                    )
                )) {

                throw new SecurityException(
                    "Please log in as admin"
                );
            }

            String out = switch (p) {

                // PUBLIC COMPLAINT SUBMISSION
                case "/api/complaints" -> {
                    rateLimit(x);
                    yield svc.submit(
                        q.get("category"),
                        q.get("description")
                    ).json();
                }

                // PUBLIC COMPLAINT TRACKING
                case "/api/track" ->
                    svc.get(q.get("id")).json();

                // PUBLIC COMMUNITY FEED
                case "/api/feed" ->
                    arr(svc.list(null, null));

                // PUBLIC UPVOTE
                case "/api/upvote" ->
                    svc.upvote(q.get("id")).json();

                // ADMIN LOGIN
                case "/api/admin/login" -> {

                    byte[] expected =
                        ADMIN_PW.getBytes(StandardCharsets.UTF_8);

                    byte[] supplied =
                        String.valueOf(q.get("password"))
                        .getBytes(StandardCharsets.UTF_8);

                    if (!MessageDigest.isEqual(expected, supplied)) {
                        throw new SecurityException("Wrong password");
                    }

                    String t = UUID.randomUUID().toString();

                    sessions.add(t);

                    yield "{\"token\":" + Complaint.q(t) + "}";
                }

                // ADMIN COMPLAINT LIST
                case "/api/admin/complaints" ->
                    arr(svc.list(
                        q.get("status"),
                        q.get("category")
                    ));

                // ADMIN STATUS UPDATE
                case "/api/admin/update" ->
                    svc.update(
                        q.get("id"),
                        q.get("status"),
                        q.get("note")
                    ).json();

                // ADMIN ANALYTICS
                case "/api/admin/stats" ->
                    svc.stats();

                default ->
                    throw new IllegalArgumentException(
                        "Unknown endpoint"
                    );
            };

            send(
                x,
                200,
                "application/json",
                out.getBytes(StandardCharsets.UTF_8)
            );

        } catch (SecurityException e) {

            err(x, 401, e.getMessage());

        } catch (IllegalArgumentException e) {

            err(x, 400, e.getMessage());

        } catch (IllegalStateException e) {

            err(x, 429, e.getMessage());

        } catch (Exception e) {

            e.printStackTrace();
            err(x, 500, "Server error");

        }
    }

    // LIMIT COMPLAINT SUBMISSIONS
    static void rateLimit(HttpExchange x) {

        Deque<Long> d = hits.computeIfAbsent(
            x.getRemoteAddress().getAddress().hashCode(),
            k -> new ConcurrentLinkedDeque<>()
        );

        long now = System.currentTimeMillis();

        while (!d.isEmpty() && now - d.peekFirst() > 60000) {
            d.pollFirst();
        }

        if (d.size() >= 5) {
            throw new IllegalStateException(
                "Too many submissions, please wait a minute"
            );
        }

        d.addLast(now);
    }

    // CONVERT COMPLAINTS TO JSON ARRAY
    static String arr(List<Complaint> l) {

        return "[" +
            l.stream()
            .map(Complaint::json)
            .collect(Collectors.joining(",")) +
            "]";
    }

    // SEND ERROR RESPONSE
    static void err(
        HttpExchange x, int code, String m
    ) throws IOException {

        send(
            x,
            code,
            "application/json",
            ("{\"error\":" +
                Complaint.q(String.valueOf(m)) +
                "}").getBytes(StandardCharsets.UTF_8)
        );
    }

    // SEND RESPONSE
    static void send(
        HttpExchange x,
        int code,
        String type,
        byte[] b
    ) throws IOException {

        x.getResponseHeaders().set(
            "Content-Type",
            type + "; charset=utf-8"
        );

        x.sendResponseHeaders(code, b.length);

        try (OutputStream o = x.getResponseBody()) {
            o.write(b);
        }
    }

    // SERVE WEBSITE FILES
    static void serveStatic(
        HttpExchange x, String p
    ) throws IOException {

        Path root = Path.of("public")
            .toAbsolutePath()
            .normalize();

        Path f = root.resolve(
            p.equals("/") ? "index.html" : p.substring(1)
        ).normalize();

        if (!f.startsWith(root) || !Files.isRegularFile(f)) {
            err(x, 404, "Not found");
            return;
        }

        String n = f.toString();

        String type =
            n.endsWith(".html") ? "text/html" :
            n.endsWith(".css") ? "text/css" :
            n.endsWith(".js") ? "text/javascript" :
            "application/octet-stream";

        send(
            x,
            200,
            type,
            Files.readAllBytes(f)
        );
    }

    // READ REQUEST PARAMETERS
    static Map<String, String> params(
        HttpExchange x
    ) throws IOException {

        Map<String, String> m = new HashMap<>();

        String raw = x.getRequestURI().getRawQuery();

        String body = new String(
            x.getRequestBody().readNBytes(20000),
            StandardCharsets.UTF_8
        );

        for (String s : new String[]{
            raw == null ? "" : raw,
            body
        }) {

            for (String kv : s.split("&")) {

                int i = kv.indexOf('=');

                if (i > 0) {

                    m.put(
                        URLDecoder.decode(
                            kv.substring(0, i),
                            StandardCharsets.UTF_8
                        ),
                        URLDecoder.decode(
                            kv.substring(i + 1),
                            StandardCharsets.UTF_8
                        )
                    );
                }
            }
        }

        return m;
    }
}
