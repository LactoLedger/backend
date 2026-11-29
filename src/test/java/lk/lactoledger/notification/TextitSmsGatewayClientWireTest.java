package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

/**
 * The textit.biz client over a real HTTP connection to a JDK HttpServer on 127.0.0.1, built by the real
 * NotificationConfig with short timeouts (SRS 4.4, Constraint 4, REQ-FUNC-SMS.7). No assertion message prints the key.
 * Traceability (SRS Appendix F): TC-BB-SMS-07.
 */
class TextitSmsGatewayClientWireTest {

	private static final String SUCCESS = "{\"ok\":true}";
	private static final String SINHALA = "සුභ දවසක්";

	private record Seen(String method, Map<String, String> headers, String body) {
	}

	private HttpServer server;
	private final List<Seen> seen = new CopyOnWriteArrayList<>();
	private volatile HttpHandler handler;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.setExecutor(Executors.newCachedThreadPool());
		server.createContext("/send", exchange -> {
			seen.add(record(exchange));
			handler.handle(exchange);
		});
		server.createContext("/elsewhere", exchange -> {
			seen.add(record(exchange));
			respond(exchange, 200, SUCCESS);
		});
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
		((java.util.concurrent.ExecutorService) server.getExecutor()).shutdownNow();
	}

	private String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/send";
	}

	/** Built by the real config code, with short timeouts. */
	private SmsGatewayClient client(String baseUrl) {
		TextitProperties properties = new TextitProperties("wire-key", baseUrl, 300, 500);
		return new NotificationConfig().smsGatewayClient(properties,
				new DefaultListableBeanFactory().getBeanProvider(org.springframework.web.client.RestClient.Builder.class));
	}

	private static Seen record(HttpExchange exchange) throws IOException {
		String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		Map<String, String> headers = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		exchange.getRequestHeaders().forEach((k, v) -> headers.put(k, v.get(0)));
		return new Seen(exchange.getRequestMethod(), headers, body);
	}

	private static void respond(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
		exchange.close();
	}

	// Given a 200 answer
	// When an ASCII message is sent over real HTTP
	// Then it is a success and the server saw a JSON POST with the exact headers and only "to" and "text"
	@Test
	void reqFuncSms7_given200_whenSentOverHttp_thenSuccessAndJsonPost() {
		handler = exchange -> respond(exchange, 200, SUCCESS);

		SmsDispatchResult result = client(url()).send("077 123 4567", "Hello");

		assertThat(result.isSuccess()).isTrue();
		assertThat(seen).hasSize(1);
		Seen request = seen.get(0);
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.headers()).containsEntry("Content-Type", "application/json")
				.containsEntry("Accept", "*/*").containsEntry("X-API-VERSION", "v1")
				.containsEntry("Authorization", "Basic wire-key");
		assertThat(request.body()).isEqualTo("{\"to\":\"94771234567\",\"text\":\"Hello\"}");
	}

	// Given a Sinhala message
	// When sent over real HTTP
	// Then the UTF-8 JSON body carries the text intact
	@Test
	void reqFuncSms4_givenSinhalaMessage_whenSentOverHttp_thenIntactUtf8Json() {
		handler = exchange -> respond(exchange, 200, "");

		SmsDispatchResult result = client(url()).send("0771234567", SINHALA);

		assertThat(result.isSuccess()).isTrue();
		assertThat(seen.get(0).body()).isEqualTo("{\"to\":\"94771234567\",\"text\":\"" + SINHALA + "\"}");
	}

	// Given a server that answers after the read timeout
	// When a message is sent
	// Then the call returns a failure with the fixed text, well before the server answers
	@Test
	void reqFuncSms7_givenSlowServer_whenSent_thenFixedFailureWithinBound() {
		handler = exchange -> {
			try {
				Thread.sleep(3000);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			respond(exchange, 200, SUCCESS);
		};
		long started = System.nanoTime();

		SmsDispatchResult result = client(url()).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable");
		assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(2000);
	}

	// Given a 500, a 401 with a body, and a 200 with an empty body
	// When a message is sent
	// Then the errors are failures with the fixed status detail, the empty 200 is a success
	@Test
	void reqFuncSms7_givenErrorOrEmpty200_whenSent_thenFixedFailureOrSuccess() {
		SmsGatewayClient client = client(url());

		handler = exchange -> respond(exchange, 500, "wire-key");
		SmsDispatchResult serverError = client.send("0771234567", "Hello");
		handler = exchange -> respond(exchange, 401, "{\"error\":\"auth\"}");
		SmsDispatchResult unauthorised = client.send("0771234567", "Hello");
		handler = exchange -> respond(exchange, 200, "");
		SmsDispatchResult empty = client.send("0771234567", "Hello");

		assertThat(serverError.isSuccess()).isFalse();
		assertThat(serverError.detail()).isEqualTo("gateway status 500");
		assertThat(unauthorised.detail()).isEqualTo("gateway status 401");
		assertThat(empty.isSuccess()).isTrue();
	}

	// Given a 302 redirect to another local path
	// When a message is sent
	// Then the redirect is not followed (the API key is never re-sent) and the result is a failure
	@Test
	void reqFuncSms7_givenRedirect_whenSent_thenNotFollowedAndFailure() {
		handler = exchange -> {
			exchange.getResponseHeaders().add("Location", "/elsewhere");
			respond(exchange, 302, "");
		};

		SmsDispatchResult result = client(url()).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(seen).hasSize(1);
	}

	// Given a 5 MB response
	// When a message is sent
	// Then it is a failure with the fixed text, in bounded time
	@Test
	void reqFuncSms7_givenHugeResponse_whenSent_thenCappedFailureInBoundedTime() {
		handler = exchange -> {
			exchange.sendResponseHeaders(200, 0);
			try (OutputStream out = exchange.getResponseBody()) {
				byte[] chunk = ("{\"status\":\"success\",\"data\":\"" + "x".repeat(60000)).getBytes(StandardCharsets.UTF_8);
				for (int i = 0; i < 90; i++) {
					out.write(chunk);
				}
			}
			catch (IOException e) {
				// The client stops reading at the cap and closes the connection.
			}
		};
		long started = System.nanoTime();

		SmsDispatchResult result = client(url()).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway response too large");
		assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3000);
	}

	/** Headers go out, then the body never completes (declared length 1000). */
	private static void stallBody(HttpExchange exchange) throws IOException {
		exchange.sendResponseHeaders(200, 1000);
		exchange.getResponseBody().write('{');
		exchange.getResponseBody().flush();
		try {
			Thread.sleep(20_000);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Headers go out, then one byte every 200 ms, forever. */
	private static void trickleBody(HttpExchange exchange) throws IOException {
		exchange.sendResponseHeaders(200, 0);
		try {
			while (true) {
				exchange.getResponseBody().write('x');
				exchange.getResponseBody().flush();
				Thread.sleep(200);
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		catch (IOException e) {
			// The client closed the connection at its deadline.
		}
	}

	// Given a server that sends the headers and then stalls the body
	// When a message is sent
	// Then the whole call is cut at the deadline: a failure with the fixed text, well under 3 s
	@Test
	void reqFuncSms7_givenStalledBody_whenSent_thenDeadlineCutsTheCall() {
		handler = TextitSmsGatewayClientWireTest::stallBody;
		long started = System.nanoTime();

		SmsDispatchResult result = client(url()).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable");
		assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3000);
	}

	// Given a server that declares 1000 bytes, sends 1 and closes the connection
	// When a message is sent
	// Then the result is a failure with the fixed text
	@Test
	void reqFuncSms7_givenTruncatedBody_whenSent_thenGatewayUnreachable() {
		handler = exchange -> {
			exchange.sendResponseHeaders(200, 1000);
			exchange.getResponseBody().write('{');
			exchange.getResponseBody().flush();
			exchange.close();
		};

		SmsDispatchResult result = client(url()).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable");
	}

	// Given a server that trickles one byte every 200 ms forever
	// When a message is sent
	// Then the same deadline applies
	@Test
	void reqFuncSms7_givenTricklingBody_whenSent_thenDeadlineCutsTheCall() {
		handler = TextitSmsGatewayClientWireTest::trickleBody;
		long started = System.nanoTime();

		SmsDispatchResult result = client(url()).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable");
		assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3000);
	}

	// Given two stalled calls on a 2-thread pool
	// When a normal call and a third task follow
	// Then the next send succeeds and the pool can still run a task (no thread is held forever)
	@Test
	void reqFuncSms7_givenTwoStalledCalls_whenNextCallsFollow_thenPoolNotExhausted() throws Exception {
		SmsGatewayClient client = client(url());
		handler = TextitSmsGatewayClientWireTest::stallBody;
		java.util.concurrent.ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			var first = pool.submit(() -> client.send("0771234567", "Hello"));
			var second = pool.submit(() -> client.send("0771234567", "Hello"));
			assertThat(first.get(3, java.util.concurrent.TimeUnit.SECONDS).isSuccess()).isFalse();
			assertThat(second.get(3, java.util.concurrent.TimeUnit.SECONDS).isSuccess()).isFalse();

			handler = exchange -> respond(exchange, 200, SUCCESS);
			assertThat(client.send("0771234567", "Hello").isSuccess()).isTrue();
			assertThat(pool.submit(() -> 1).get(1, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
	}

	// Given a server that has been stopped
	// When a message is sent
	// Then the connection is refused and the result is a quick failure
	@Test
	void reqFuncSms7_givenConnectionRefused_whenSent_thenQuickFailure() {
		String refused = url();
		server.stop(0);
		long started = System.nanoTime();

		SmsDispatchResult result = client(refused).send("0771234567", "Hello");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable");
		assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(2000);
	}
}
