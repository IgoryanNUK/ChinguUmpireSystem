package ru.cus.client.api;

import ru.cus.client.config.ServerAddress;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Liveness only. No credentials, no redirects and no assertion of server identity or DB readiness. */
public final class ServerHealthClient {
    private static final int MAX_BODY = 4096;
    private static final Pattern UP = Pattern.compile("\\s*\\{\\s*\"status\"\\s*:\\s*\"UP\"\\s*}\\s*");
    private final HttpClient http = HttpClient.newBuilder()
            .proxy(ProxySelector.of(null)).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();

    public enum State { AVAILABLE, NOT_CONFIGURED, UNREACHABLE, INVALID_RESPONSE }
    public record Result(State state, String detail) {
        public boolean available() { return state == State.AVAILABLE; }
    }

    public CompletableFuture<Result> check(ServerAddress address) {
        if (!address.configured()) return CompletableFuture.completedFuture(
                new Result(State.NOT_CONFIGURED, "Укажите адрес сервера."));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + address.display() + "/api/v1/health"))
                .timeout(Duration.ofSeconds(4)).header("Accept", "application/json").GET().build();
        CompletableFuture<HttpResponse<byte[]>> exchange = http.sendAsync(request, ignored -> new LimitedBody());
        // Bound the entire exchange, including receipt of the body.
        CompletableFuture<Result> result = exchange.copy().orTimeout(5, TimeUnit.SECONDS).handle((response, error) -> {
            if (error != null) {
                if (!exchange.isDone()) exchange.cancel(true);
                Throwable cause = error;
                while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
                if (cause instanceof InvalidBodyException) return new Result(State.INVALID_RESPONSE, "Слишком большой ответ сервера.");
                return new Result(State.UNREACHABLE, "Проверьте адрес, сеть и запущен ли сервер.");
            }
            if (response.statusCode() != 200) return new Result(State.INVALID_RESPONSE, "Сервер ответил HTTP " + response.statusCode() + ".");
            if (!UP.matcher(new String(response.body(), StandardCharsets.UTF_8)).matches())
                return new Result(State.INVALID_RESPONSE, "Ответ не соответствует API Chingu Umpire System.");
            return new Result(State.AVAILABLE, "HTTP API отвечает. Состояние базы данных не проверено.");
        });
        result.whenComplete((value, error) -> { if (result.isCancelled()) exchange.cancel(true); });
        return result;
    }

    private static final class InvalidBodyException extends RuntimeException { }

    static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        LimitedBody() { this(MAX_BODY); }
        LimitedBody(int limit) { this.limit = limit; }
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > limit - bytes.size()) {
                    subscription.cancel(); result.completeExceptionally(new InvalidBodyException()); return;
                }
                byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { result.completeExceptionally(error); }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
