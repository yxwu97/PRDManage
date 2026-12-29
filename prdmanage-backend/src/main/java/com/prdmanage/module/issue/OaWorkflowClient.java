package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscriber;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class OaWorkflowClient {
    private final ObjectMapper json;
    private final HttpClient client;
    private final int limit;

    OaWorkflowClient(ObjectMapper json, @Value("${prdmanage.oa-sync.connect-timeout}") Duration connectTimeout,
                     @Value("${prdmanage.oa-sync.max-response-bytes}") int limit) {
        if (limit <= 0) throw new IllegalArgumentException("OA 回包上限须为正数");
        this.json = json;
        this.limit = limit;
        client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(connectTimeout).build();
    }

    public interface Settings {
        String workflowType();
        String endpointUrl();
        String startDate();
        int timeoutSeconds();
    }

    public ArrayNode fetch(Settings settings, Token token) {
        token.check();
        var body = json.createObjectNode().put("wftype", settings.workflowType());
        if (settings.startDate() != null) body.put("date", settings.startDate());
        var request = HttpRequest.newBuilder(URI.create(settings.endpointUrl()))
                .header("Content-Type", "application/json").timeout(Duration.ofSeconds(settings.timeoutSeconds()))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        var pending = client.sendAsync(request, ignored -> new LimitedBody(limit));
        token.attach(pending);
        try {
            var response = pending.get(settings.timeoutSeconds(), TimeUnit.SECONDS);
            token.check();
            if (response.statusCode() != 200) throw new IllegalStateException("OA 返回 HTTP " + response.statusCode());
            var document = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(response.body());
            if (document == null || !"0".equals(document.path("code").textValue())) {
                throw new IllegalStateException("OA 业务响应失败，请核对流程配置及 OA 服务");
            }
            if (!(document.path("data") instanceof ArrayNode rows)) throw new IllegalStateException("OA 回包缺少 data 数组");
            return rows;
        } catch (TimeoutException e) {
            throw new IllegalStateException("OA 拉取超时", e);
        } catch (ExecutionException e) {
            token.check();
            var cause = e.getCause();
            if (cause instanceof java.net.http.HttpTimeoutException) throw new IllegalStateException("OA 拉取超时", e);
            if (cause instanceof BodyTooLarge) throw new IllegalStateException(cause.getMessage(), e);
            throw new IllegalStateException("OA 连接失败或回包传输中断", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("OA 拉取已中断");
        } catch (IOException e) {
            throw new IllegalStateException("OA 回包不是完整的 JSON", e);
        } finally {
            pending.cancel(true);
            token.detach();
        }
    }

    @PreDestroy
    void close() { client.shutdownNow(); }

    public static class Token {
        private volatile boolean cancelled;
        private CompletableFuture<?> request;

        public synchronized void cancel() {
            cancelled = true;
            if (request != null) request.cancel(true);
        }

        public void check() {
            if (cancelled) throw new CancellationException("OA 同步已停止");
        }

        private synchronized void attach(CompletableFuture<?> future) {
            if (cancelled) future.cancel(true);
            request = future;
        }

        private synchronized void detach() { request = null; }
    }

    private static final class BodyTooLarge extends IOException {
        BodyTooLarge() { super("OA 回包超过部署允许的字节数"); }
    }

    private static final class LimitedBody implements BodySubscriber<byte[]> {
        private final BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private final long limit;
        private Flow.Subscription subscription;
        private long received;

        LimitedBody(int limit) { this.limit = limit; }

        public CompletionStage<byte[]> getBody() { return delegate.getBody(); }

        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            delegate.onSubscribe(subscription);
        }

        public void onNext(List<ByteBuffer> buffers) {
            for (var buffer : buffers) received += buffer.remaining();
            if (received > limit) {
                subscription.cancel();
                delegate.onError(new BodyTooLarge());
                return;
            }
            delegate.onNext(buffers);
        }

        public void onError(Throwable error) { delegate.onError(error); }
        public void onComplete() { delegate.onComplete(); }
    }
}
