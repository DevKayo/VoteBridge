package dev.devkayo.votebridge.common.site;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import dev.devkayo.votebridge.common.config.Section;
import dev.devkayo.votebridge.common.config.SiteSettings;
import dev.devkayo.votebridge.common.config.Yaml;

/** Blocking client for the MinecraftVote.net plugin API. */
public final class SiteClient implements VoteApi {

    private static final String KEY_HEADER = "X-API-Key";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final int PAGE_SIZE = 100;

    private static final int MAX_BODY_BYTES = 1024 * 1024;

    private final SiteSettings settings;
    private final HttpClient http;
    private final String userAgent;

    public SiteClient(SiteSettings settings, String version) {
        this.settings = settings;
        this.userAgent = "VoteBridge/" + version;
        this.http = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                // A redirect would carry the X-API-Key header to wherever it points.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public List<RemoteVote> unclaimedVotes() throws IOException {
        Object body = get("/api/v1/plugin/votes?unclaimedOnly=true&limit=" + PAGE_SIZE);
        List<RemoteVote> votes = new ArrayList<>();
        if (body instanceof List<?> items) {
            for (Object item : items) {
                RemoteVote vote = vote(Section.of(item));
                if (vote != null) {
                    votes.add(vote);
                }
            }
        }
        return votes;
    }

    @Override
    public int claim(String username) throws IOException {
        HttpRequest request = request("/api/v1/plugin/vote/claim")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + escape(username) + "\"}"))
                .build();
        return Section.of(send(request)).integer("claimed", 0);
    }

    public SiteInfo info() throws IOException {
        Section body = Section.of(get("/api/v1/plugin/info"));
        Object rank = body.value("rank");
        return new SiteInfo(
                body.string("name", ""),
                body.string("slug", ""),
                body.string("url", ""),
                rank instanceof Number number ? number.intValue() : null,
                body.integer("votesMonth", 0),
                body.integer("votesTotal", 0),
                body.bool("online", false),
                body.integer("playersOnline", 0),
                body.integer("playersMax", 0));
    }

    private Object get(String path) throws IOException {
        return send(request(path).GET().build());
    }

    private HttpRequest.Builder request(String path) throws IOException {
        if (!settings.url().regionMatches(true, 0, "https://", 0, 8)) {
            throw new IOException("site.url has to start with https://, the API key would travel in"
                    + " clear text otherwise");
        }
        return HttpRequest.newBuilder(URI.create(settings.url() + path))
                .timeout(TIMEOUT)
                .header(KEY_HEADER, settings.key())
                .header("Accept", "application/json")
                .header("User-Agent", userAgent);
    }

    private Object send(HttpRequest request) throws IOException {
        HttpResponse<InputStream> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Request interrupted", interrupted);
        }
        String body = read(response.body(), TIMEOUT);
        int status = response.statusCode();
        if (status / 100 == 3) {
            String target = response.headers().firstValue("Location").orElse("another address");
            throw new SiteException(status, "HTTP " + status + ": the API answered with a redirect to "
                    + target + ". Set site.url to the address it points to.");
        }
        if (status / 100 != 2) {
            throw new SiteException(status, describe(status, body));
        }
        try {
            return Yaml.readValue(body);
        } catch (RuntimeException notJson) {
            throw new IOException("The API answered with something that is not JSON", notJson);
        }
    }

    /**
     * The request timeout only covers the wait for the headers, so a server that
     * sends the body slowly or stops halfway would block the poller for good.
     * Closing the stream from the timer ends a blocked read.
     */
    static String read(InputStream stream, Duration deadline) throws IOException {
        AtomicBoolean timedOut = new AtomicBoolean();
        CompletableFuture<Void> watch = new CompletableFuture<>();
        watch.orTimeout(deadline.toMillis(), TimeUnit.MILLISECONDS).whenComplete((done, error) -> {
            if (error != null) {
                timedOut.set(true);
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // the reader fails on its own
                }
            }
        });
        try (InputStream in = stream) {
            byte[] bytes;
            try {
                bytes = in.readNBytes(MAX_BODY_BYTES + 1);
            } catch (IOException error) {
                if (timedOut.get()) {
                    throw new IOException("The API answer did not arrive completely within "
                            + deadline.toSeconds() + " seconds", error);
                }
                throw error;
            }
            if (timedOut.get()) {
                throw new IOException("The API answer did not arrive completely within "
                        + deadline.toSeconds() + " seconds");
            }
            if (bytes.length > MAX_BODY_BYTES) {
                throw new IOException("The API answer is larger than " + MAX_BODY_BYTES + " bytes");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } finally {
            watch.complete(null);
        }
    }

    private static String describe(int status, String body) {
        String message;
        try {
            message = Section.of(Yaml.readValue(body)).string("message", "");
        } catch (RuntimeException notJson) {
            message = "";
        }
        return "HTTP " + status + (message.isEmpty() ? "" : ": " + message);
    }

    private static RemoteVote vote(Section item) {
        String id = item.string("id", "");
        String username = item.string("username", "");
        if (id.isEmpty() || username.isEmpty()) {
            return null;
        }
        return new RemoteVote(id, username, instant(item.string("createdAt", "")), item.bool("claimed", false));
    }

    private static Instant instant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            return Instant.EPOCH;
        }
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    @Override
    public String toString() {
        return "SiteClient[" + settings + "]";
    }
}
