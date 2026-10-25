package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlWebIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

/**
 * Proof of Payment and Reversal uploads on a REAL servlet container (RANDOM_PORT, Tomcat) over real HTTP with the JDK
 * HttpClient, a real staff login and hand-built multipart/form-data bodies, on a real MySQL 8.4 (REQ-FUNC-DISB.3, .7;
 * INV-05, INV-07; ADR-0010 D1 and D2; ADR-0013 D5). No MockMvc: this is the first test of the container's multipart
 * ceiling and of the MaxUploadSizeExceededException mapping. Not @Transactional, because the server runs in its own
 * threads: rows are committed and deleted in @AfterEach, and stored files are deleted. Fake values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-03, TC-WB-DISB-05, TC-WB-DISB-07.
 */
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementRealContainerIntegrationTest extends AbstractMySqlWebIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String BOUNDARY = "----lactoledger-test-boundary-7d3f";
	private static final String INVALID_PROOF = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"A valid Proof of Payment file (PDF or image) is required\",\"meta\":null}";
	private static final String INVALID_JUSTIFICATION = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"A Proof of Payment / justification file is required for a Reversal\",\"meta\":null}";
	private static final String UNSUPPORTED = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"Unsupported media type\",\"meta\":null}";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);

	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ProofStorageProperties proofProperties;

	private final HttpClient http = HttpClient.newHttpClient();
	private DisbursementTestSupport support;
	private Path storageDir;
	private Set<String> filesBefore;
	private String center;
	private String adminId;
	private String token;

	@BeforeEach
	void setUp() throws Exception {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		Files.createDirectories(storageDir);
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		center = support.center();
		adminId = support.admin(center, encoder.encode(PASSWORD));
		token = login(support.username(adminId));
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	// ---- real HTTP helpers ----------------------------------------------------------------------------------

	private record Reply(int status, String body) {
	}

	/** One multipart part: a file part when fileName is not null, otherwise a plain form field. */
	private record Part(String name, String fileName, String contentType, byte[] content) {

		static Part file(String name, String fileName, byte[] content) {
			return new Part(name, fileName, "application/pdf", content);
		}

		static Part field(String name, String value) {
			return new Part(name, null, null, value.getBytes(StandardCharsets.UTF_8));
		}
	}

	private static byte[] multipart(Part... parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (Part part : parts) {
			String disposition = "Content-Disposition: form-data; name=\"" + part.name() + "\""
					+ (part.fileName() == null ? "" : "; filename=\"" + part.fileName() + "\"");
			String type = part.contentType() == null ? "" : "\r\nContent-Type: " + part.contentType();
			out.writeBytes(("--" + BOUNDARY + "\r\n" + disposition + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
			out.writeBytes(part.content());
			out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		}
		out.writeBytes(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return out.toByteArray();
	}

	private Reply send(String method, String path, String contentType, byte[] body, String bearer) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.timeout(Duration.ofSeconds(60)).method(method, BodyPublishers.ofByteArray(body));
		if (contentType != null) {
			request.header("Content-Type", contentType);
		}
		if (bearer != null) {
			request.header("Authorization", "Bearer " + bearer);
		}
		HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
		return new Reply(response.statusCode(), response.body());
	}

	private Reply sendMultipart(String method, String path, byte[] body) throws Exception {
		return send(method, path, "multipart/form-data; boundary=" + BOUNDARY, body, token);
	}

	/**
	 * For a body above the container ceiling. Tomcat answers 400 as soon as the limit is crossed and closes the connection
	 * (Connection: close) without reading the rest, so a client that is still writing gets "connection aborted" and the
	 * JDK HttpClient reports that instead of the answer. This helper writes in one thread and reads in another, and
	 * ignores the writer's abort, which is what a patient client sees.
	 */
	private Reply sendOversize(String method, String path, byte[] body) throws Exception {
		String crlf = "\r\n";
		String head = method + " " + path + " HTTP/1.1" + crlf + "Host: localhost" + crlf + "Authorization: Bearer "
				+ token + crlf + "Content-Type: multipart/form-data; boundary=" + BOUNDARY + crlf + "Content-Length: "
				+ body.length + crlf + crlf;
		try (Socket socket = new Socket("localhost", port)) {
			socket.setSoTimeout(30000);
			Thread writer = new Thread(() -> {
				try {
					OutputStream out = socket.getOutputStream();
					out.write(head.getBytes(StandardCharsets.UTF_8));
					out.write(body);
					out.flush();
				}
				catch (IOException serverClosedEarly) {
					// Expected: the server has already answered.
				}
			});
			writer.start();
			String raw = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			writer.join();
			return parseRaw(raw);
		}
	}

	/** Status line plus a chunked or plain body, which is all this server sends for these errors. */
	private static Reply parseRaw(String raw) {
		int status = Integer.parseInt(raw.substring(raw.indexOf(' ') + 1, raw.indexOf(' ') + 4));
		String rest = raw.substring(raw.indexOf("\r\n\r\n") + 4);
		StringBuilder body = new StringBuilder();
		while (!rest.isEmpty()) {
			int lineEnd = rest.indexOf("\r\n");
			int size = Integer.parseInt(rest.substring(0, lineEnd).trim(), 16);
			if (size == 0) {
				break;
			}
			body.append(rest, lineEnd + 2, lineEnd + 2 + size);
			rest = rest.substring(lineEnd + 2 + size + 2);
		}
		return new Reply(status, body.toString());
	}

	private String login(String username) throws Exception {
		Reply reply = send("POST", "/api/v1/auth/staff/login", "application/json",
				("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}").getBytes(StandardCharsets.UTF_8),
				null);
		assertThat(reply.status()).isEqualTo(200);
		return JsonPath.read(reply.body(), "$.data.token");
	}

	private Reply uploadProof(String disbursementId, Part... parts) throws Exception {
		return sendMultipart("PUT", "/api/v1/disbursements/" + disbursementId + "/proof-of-payment", multipart(parts));
	}

	private Reply flag(String disbursementId) throws Exception {
		return send("POST", "/api/v1/disbursements/" + disbursementId + "/flag", "application/json",
				"{\"reason\":\"Wrong amount\"}".getBytes(StandardCharsets.UTF_8), token);
	}

	private Reply reverse(String disbursementId, Part... parts) throws Exception {
		return sendMultipart("POST", "/api/v1/disbursements/" + disbursementId + "/reversal", multipart(parts));
	}

	private static byte[] pdfOfSize(long size) {
		byte[] bytes = new byte[(int) size];
		System.arraycopy(PDF, 0, bytes, 0, PDF.length);
		return bytes;
	}

	private void assertNothingStored() {
		assertThat(DisbursementTestSupport.newFiles(storageDir, filesBefore)).isEmpty();
	}

	// ---- DISB.3 / DISB.7 ------------------------------------------------------------------------------------

	// Given a Farmer backed by the Ledger (100.00) and an INITIATED Disbursement of 40.00
	// When the Admin PUTs a valid PDF as proofFile over real HTTP
	// Then 200 with status CONFIRMED and the balance dropped once, by exactly 40.00, with one stored file
	@Test
	void reqFuncDisb3_givenValidPdf_whenPutOverRealHttp_then200ConfirmedAndBalanceDroppedOnce() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");

		Reply reply = uploadProof(disbursement, Part.file("proofFile", "proof.pdf", PDF));

		assertThat(reply.status()).isEqualTo(200);
		assertThat((String) JsonPath.read(reply.body(), "$.data.status")).isEqualTo("CONFIRMED");
		assertThat(support.status(disbursement)).isEqualTo("CONFIRMED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("60.00");
		assertThat(support.entryCount(farmer)).isEqualTo(2);
		assertThat(DisbursementTestSupport.newFiles(storageDir, filesBefore)).hasSize(1);
	}

	// Given a CONFIRMED and flagged Disbursement of 40.00 (balance 60.00)
	// When the Admin POSTs the reversal with a justification file and a reason field over real HTTP
	// Then 201, the balance is restored to 100.00 once, and the original stays DISPUTED
	@Test
	void reqFuncDisb7_givenFlaggedDisbursement_whenReversalPostedOverRealHttp_then201AndBalanceRestored()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");
		assertThat(uploadProof(disbursement, Part.file("proofFile", "proof.pdf", PDF)).status()).isEqualTo(200);
		assertThat(flag(disbursement).status()).isEqualTo(200);

		Reply reply = reverse(disbursement, Part.file("justificationFile", "why.pdf", PDF),
				Part.field("reason", "Paid twice by mistake"));

		assertThat(reply.status()).isEqualTo(201);
		assertThat((String) JsonPath.read(reply.body(), "$.data.reversalOfDisbursementId")).isEqualTo(disbursement);
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(support.entryCount(farmer)).isEqualTo(3);
		assertThat(support.status(disbursement)).isEqualTo("DISPUTED");
	}

	// Given an INITIATED Disbursement
	// When the PUT has no proofFile part (only another part), and when the Reversal has no justificationFile
	// Then each is 400 with the exact text, and nothing changes
	@Test
	void reqFuncDisb3_givenMissingPart_whenPutOverRealHttp_then400ExactTextAndNothingChanges() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");

		Reply reply = uploadProof(disbursement, Part.file("other", "x.pdf", PDF));

		assertThat(reply.status()).isEqualTo(400);
		assertThat(reply.body()).isEqualTo(INVALID_PROOF);
		assertThat(support.status(disbursement)).isEqualTo("INITIATED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		assertNothingStored();

		String flagged = support.initiated(farmer, adminId, "10.00", "CASH");
		jdbcTemplate.update("UPDATE disbursement SET status = 'DISPUTED', dispute_reason = 'r' WHERE disbursement_id = ?",
				flagged);
		Reply noFile = reverse(flagged, Part.field("reason", "Because"));
		assertThat(noFile.status()).isEqualTo(400);
		assertThat(noFile.body()).isEqualTo(INVALID_JUSTIFICATION);
		assertNothingStored();
	}

	// Given an INITIATED Disbursement and a body above the container ceiling (configured maximum plus 64 KiB)
	// When the PUT is sent over real HTTP
	// Then 400 with the Proof of Payment text from the global handler (MaxUploadSizeExceededException), nothing is stored,
	//      the row is INITIATED and the balance is unchanged
	@Test
	void reqFuncDisb3_givenBodyAboveContainerCeiling_whenPut_then400ProofTextFromGlobalHandlerAndNothingStored()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");
		long aboveCeiling = proofProperties.maxBytes() + ProofStorageConfig.MULTIPART_MARGIN_BYTES + 1;

		Reply reply = sendOversize("PUT", "/api/v1/disbursements/" + disbursement + "/proof-of-payment",
				multipart(Part.file("proofFile", "big.pdf", pdfOfSize(aboveCeiling))));

		assertThat(reply.status()).isEqualTo(400);
		assertThat(reply.body()).isEqualTo(INVALID_PROOF);
		assertThat(support.status(disbursement)).isEqualTo("INITIATED");
		assertThat(support.fileRef(disbursement)).isNull();
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		assertNothingStored();
	}

	// Given an INITIATED Disbursement and a file one byte over the configured maximum, still under the container ceiling
	// When the PUT is sent over real HTTP
	// Then 400 with the same text, produced by our validator, and nothing is stored or changed
	@Test
	void reqFuncDisb3_givenFileBetweenMaximumAndCeiling_whenPut_then400FromOurValidatorAndNothingStored()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");

		Reply reply = uploadProof(disbursement,
				Part.file("proofFile", "big.pdf", pdfOfSize(proofProperties.maxBytes() + 1)));

		assertThat(reply.status()).isEqualTo(400);
		assertThat(reply.body()).isEqualTo(INVALID_PROOF);
		assertThat(support.status(disbursement)).isEqualTo("INITIATED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertNothingStored();
	}

	// Given a flagged Disbursement and a justification body above the container ceiling
	// When the Reversal is POSTed over real HTTP
	// Then 400 with the Proof of Payment text (TBD-30 point 5, not the justification text); nothing stored, no Reversal
	@Test
	void reqFuncDisb7_givenReversalBodyAboveCeiling_whenPosted_then400ProofTextAndNoReversal() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String original = support.initiated(farmer, adminId, "40.00", "BANK");
		jdbcTemplate.update("UPDATE disbursement SET status = 'DISPUTED', dispute_reason = 'r' WHERE disbursement_id = ?",
				original);
		long aboveCeiling = proofProperties.maxBytes() + ProofStorageConfig.MULTIPART_MARGIN_BYTES + 1;

		Reply reply = sendOversize("POST", "/api/v1/disbursements/" + original + "/reversal",
				multipart(Part.file("justificationFile", "big.pdf", pdfOfSize(aboveCeiling)),
						Part.field("reason", "Because")));

		assertThat(reply.status()).isEqualTo(400);
		assertThat(reply.body()).isEqualTo(INVALID_PROOF);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM disbursement WHERE reversal_of_disbursement_id = ?",
				Integer.class, original)).isZero();
		assertNothingStored();
	}

	// Given an INITIATED Disbursement
	// When the client file name is "../../x.pdf" on an otherwise valid PDF
	// Then 200, and the name is neither stored (the reference is a server UUID, the file is in the storage directory
	//      only) nor echoed in the response
	@Test
	void reqFuncDisb3_givenTraversalFileName_whenPut_thenNeitherStoredNorEchoed() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");

		Reply reply = uploadProof(disbursement, Part.file("proofFile", "../../x.pdf", PDF));

		assertThat(reply.status()).isEqualTo(200);
		assertThat(reply.body()).doesNotContain("x.pdf").doesNotContain("..");
		String reference = support.fileRef(disbursement);
		assertThat(reference).matches("[0-9a-f-]{36}\\.pdf").doesNotContain("x.pdf").doesNotContain("..");
		Set<String> added = DisbursementTestSupport.newFiles(storageDir, filesBefore);
		assertThat(added).hasSize(1).allSatisfy(name -> assertThat(name).doesNotContain("x.pdf").doesNotContain(".."));
		assertThat(Files.exists(storageDir.getParent().resolve("x.pdf"))).isFalse();
		assertThat(Files.exists(storageDir.getParent().getParent().resolve("x.pdf"))).isFalse();
	}

	// Given an INITIATED Disbursement
	// When the PUT is sent with Content-Type text/plain and with application/json
	// Then 415 with the existing "Unsupported media type" body each time, and nothing changes
	@Test
	void reqFuncDisb3_givenNonMultipartContentType_whenPut_then415ExistingBody() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");

		for (String type : new String[] { "text/plain", "application/json" }) {
			Reply reply = send("PUT", "/api/v1/disbursements/" + disbursement + "/proof-of-payment", type,
					PDF, token);
			assertThat(reply.status()).as(type).isEqualTo(415);
			assertThat(reply.body()).as(type).isEqualTo(UNSUPPORTED);
		}

		assertThat(support.status(disbursement)).isEqualTo("INITIATED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertNothingStored();
	}
}
