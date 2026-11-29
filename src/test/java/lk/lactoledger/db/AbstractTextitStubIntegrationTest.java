package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;

import lk.lactoledger.notification.SmsTestSupport;
import lk.lactoledger.notification.TextitProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Real servlet container, real MySQL and the REAL textit.biz client pointed at a local JDK HttpServer stub (never the real
 * gateway). The stub records every request and answers OK, ERROR (500) or STALL (waits on a latch). Fake data only.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@FakeApplicationEnvironment
public abstract class AbstractTextitStubIntegrationTest {

	protected static final String PASSWORD = "Test-Pass-4242";

	@ServiceConnection
	static final MySQLContainer MYSQL = SharedMySqlContainer.INSTANCE;

	public enum Mode { OK, ERROR, STALL }

	public record Reply(int status, String body) {
	}

	public record StubRequest(String method, Headers headers, String body) {
	}

	private static final List<StubRequest> REQUESTS = new CopyOnWriteArrayList<>();
	private static volatile Mode mode = Mode.OK;
	private static volatile CountDownLatch latch = new CountDownLatch(1);
	private static final HttpServer STUB = startStub();

	@LocalServerPort
	protected int port;
	@Autowired
	protected JdbcTemplate jdbc;
	@Autowired
	protected PasswordEncoder encoder;
	@Autowired
	protected TextitProperties textitProperties;
	@Autowired
	@Qualifier("notificationExecutor")
	protected ThreadPoolTaskExecutor notificationExecutor;

	private final HttpClient http = HttpClient.newHttpClient();
	private final List<String> centers = new ArrayList<>();

	private static HttpServer startStub() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
			server.setExecutor(Executors.newCachedThreadPool(r -> {
				Thread t = new Thread(r, "textit-stub");
				t.setDaemon(true);
				return t;
			}));
			server.createContext("/", exchange -> {
				try (exchange; InputStream in = exchange.getRequestBody()) {
					String body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
					REQUESTS.add(new StubRequest(exchange.getRequestMethod(), exchange.getRequestHeaders(), body));
					int status = 200;
					if (mode == Mode.ERROR) {
						status = 500;
					}
					else if (mode == Mode.STALL) {
						try {
							latch.await(30, TimeUnit.SECONDS);
						}
						catch (InterruptedException e) {
							Thread.currentThread().interrupt();
						}
					}
					byte[] out = "{}".getBytes(StandardCharsets.UTF_8);
					try {
						exchange.sendResponseHeaders(status, out.length);
						exchange.getResponseBody().write(out);
					}
					catch (IOException clientGaveUp) {
						// The client deadline passed; nothing to answer.
					}
				}
			});
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void stubProperties(DynamicPropertyRegistry registry) {
		registry.add("lactoledger.textit.base-url", () -> "http://127.0.0.1:" + STUB.getAddress().getPort() + "/");
		registry.add("lactoledger.textit.read-timeout-millis", () -> "5000");
		registry.add("BCRYPT_STRENGTH", () -> "4");
		registry.add("spring.datasource.hikari.maximum-pool-size", () -> "5");
	}

	@BeforeEach
	void resetStub() {
		if (!textitProperties.baseUrl().startsWith("http://127.0.0.1:")) {
			fail("The SMS gateway is not the local stub: " + textitProperties.baseUrl());
		}
		setMode(Mode.OK);
	}

	@AfterEach
	void cleanUpStubTest() {
		latch.countDown();
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		for (String center : centers) {
			jdbc.update("DELETE FROM sms_receipt WHERE intake_id IN (SELECT intake_id FROM milk_intake_record "
					+ "WHERE collection_center_id = ?)", center);
			jdbc.update("DELETE FROM intake_idempotency_key WHERE intake_id IN (SELECT intake_id FROM "
					+ "milk_intake_record WHERE collection_center_id = ?)", center);
			jdbc.update("DELETE FROM ledger_entry WHERE farmer_id IN (SELECT farmer_id FROM farmer "
					+ "WHERE collection_center_id = ?)", center);
			jdbc.update("DELETE FROM inquiry WHERE collection_center_id = ?", center);
			jdbc.update("DELETE FROM milk_intake_record WHERE collection_center_id = ?", center);
			jdbc.update("DELETE FROM farmer WHERE collection_center_id = ?", center);
			jdbc.update("DELETE FROM collection_center_staff WHERE collection_center_id = ?", center);
			jdbc.update("DELETE FROM collection_center WHERE collection_center_id = ?", center);
		}
		centers.clear();
	}

	// ---- stub control -----------------------------------------------------------------------------------------

	protected void setMode(Mode newMode) {
		REQUESTS.clear();
		latch.countDown();
		latch = new CountDownLatch(1);
		mode = newMode;
	}

	protected List<StubRequest> stubRequests() {
		return List.copyOf(REQUESTS);
	}

	// ---- fixtures and HTTP helpers ----------------------------------------------------------------------------

	/** A new center with an Admin; returns {centerId, username}. */
	protected String[] newCenterWithAdmin() {
		DbFixtures db = new DbFixtures(jdbc);
		String center = db.center();
		centers.add(center);
		String username = "admin-" + UUID.randomUUID().toString().substring(0, 12);
		db.staffWithLogin(center, username, "ADMIN", encoder.encode(PASSWORD));
		return new String[] { center, username };
	}

	/** A center without staff, tracked for cleanup. */
	protected String newCenter() {
		String center = new DbFixtures(jdbc).center();
		centers.add(center);
		return center;
	}

	protected String login(String username) throws Exception {
		Reply reply = send("POST", "/api/v1/auth/staff/login",
				"{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}", null, null);
		assertThat(reply.status()).isEqualTo(200);
		return JsonPath.read(reply.body(), "$.data.token");
	}

	protected static String newMobile() {
		return String.format("07%08d", ThreadLocalRandom.current().nextInt(100_000_000));
	}

	/** Registers a Farmer with a real mobile number and grants SMS consent; returns {farmerId, mobile}. */
	protected String[] registerConsentedFarmer(String token) throws Exception {
		String mobile = newMobile();
		Reply created = send("POST", "/api/v1/farmers",
				"{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"FEATURE_PHONE\"}", token, null);
		assertThat(created.status()).isEqualTo(201);
		String farmerId = JsonPath.read(created.body(), "$.data.farmerId");
		Reply consent = send("POST", "/api/v1/farmers/" + farmerId + "/consent", "{}", token, null);
		assertThat(consent.status()).isEqualTo(200);
		return new String[] { farmerId, mobile };
	}

	protected Reply intake(String token, String farmerId, String centerId, String key, String volume) throws Exception {
		String body = "{\"farmerId\":\"" + farmerId + "\",\"collectionCenterId\":\"" + centerId + "\",\"volumeLiters\":"
				+ volume + ",\"lr\":30,\"fatPercent\":4.0}";
		return send("POST", "/api/v1/intakes", body, token, key);
	}

	protected Reply send(String method, String path, String json, String bearer, String idempotencyKey)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.timeout(Duration.ofSeconds(60))
				.method(method, json == null ? BodyPublishers.noBody()
						: BodyPublishers.ofString(json, StandardCharsets.UTF_8));
		if (json != null) {
			request.header("Content-Type", "application/json");
		}
		if (bearer != null) {
			request.header("Authorization", "Bearer " + bearer);
		}
		if (idempotencyKey != null) {
			request.header("Idempotency-Key", idempotencyKey);
		}
		HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
		return new Reply(response.statusCode(), response.body());
	}

	protected Reply sendRaw(String method, String path, String contentType, byte[] body, String bearer)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.timeout(Duration.ofSeconds(60)).method(method, BodyPublishers.ofByteArray(body))
				.header("Content-Type", contentType).header("Authorization", "Bearer " + bearer);
		HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
		return new Reply(response.statusCode(), response.body());
	}
}
