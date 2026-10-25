package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The encrypted local Proof of Payment storage (REQ-NF-SEC-3.1, ADR-0010 D3, D4): round trip, ciphertext on disk,
 * tamper and rename detection, server-made names, files only under the base directory, quiet idempotent delete.
 * Fake keys and contents only.
 * Traceability (SRS Appendix F): TC-SEC-01, TC-WB-DISB-03.
 */
class EncryptedFileProofStorageTest {

	private static final String KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());
	private static final String UUID_NAME = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.pdf";
	private static final byte[] CONTENT = "%PDF-1.4 SECRET-MARKER-123 proof body".getBytes(StandardCharsets.UTF_8);

	@TempDir
	Path temp;

	private Path base;
	private EncryptedFileProofStorage storage;

	@BeforeEach
	void setUp() {
		base = temp.resolve("proofs");
		storage = new EncryptedFileProofStorage(new ProofStorageProperties(base.toString(), KEY, 1024));
	}

	private Path fileOf(String reference) {
		return base.resolve(reference + ".enc");
	}

	private static boolean contains(byte[] haystack, byte[] needle) {
		return new String(haystack, StandardCharsets.ISO_8859_1)
				.contains(new String(needle, StandardCharsets.ISO_8859_1));
	}

	// Given the storage and some content
	// When it is saved and read back
	// Then the reference is "<uuid>.pdf" and the content is identical
	@Test
	void reqNfSec31_givenContent_whenSavedAndRead_thenRoundTrips() {
		String reference = storage.save(ProofFileType.PDF, CONTENT);

		assertThat(reference).matches(UUID_NAME);
		assertThat(storage.read(reference)).isEqualTo(CONTENT);
	}

	// Given a saved file
	// When the bytes on disk are inspected
	// Then neither the plaintext nor its marker appears, the file is version 1 and longer than the plaintext
	@Test
	void reqNfSec31_givenSavedFile_whenInspectingDisk_thenCiphertextOnly() throws IOException {
		String reference = storage.save(ProofFileType.PDF, CONTENT);

		byte[] onDisk = Files.readAllBytes(fileOf(reference));

		assertThat(contains(onDisk, CONTENT)).isFalse();
		assertThat(contains(onDisk, "SECRET-MARKER".getBytes())).isFalse();
		assertThat(contains(onDisk, "%PDF".getBytes())).isFalse();
		assertThat(onDisk[0]).isEqualTo((byte) 1);
		assertThat(onDisk.length).isEqualTo(1 + 12 + CONTENT.length + 16);
	}

	// Given a saved file
	// When one byte of the ciphertext, then of the version, then of the tag is changed
	// Then reading fails with the fixed message, which echoes no content
	@Test
	void reqNfSec31_givenTamperedFile_whenRead_thenFixedFailure() throws IOException {
		String reference = storage.save(ProofFileType.PDF, CONTENT);
		byte[] original = Files.readAllBytes(fileOf(reference));
		for (int index : new int[] { 20, 0, original.length - 1 }) {
			byte[] changed = original.clone();
			changed[index] ^= 0x01;
			Files.write(fileOf(reference), changed);

			assertThatThrownBy(() -> storage.read(reference)).isInstanceOf(IllegalStateException.class)
					.hasMessage("Stored Proof of Payment cannot be read").hasNoCause();
		}
	}

	// Given a saved file that is renamed to another valid reference
	// When the other reference is read
	// Then it fails: the reference is part of the authenticated data
	@Test
	void reqNfSec31_givenRenamedFile_whenRead_thenFails() throws IOException {
		String reference = storage.save(ProofFileType.PDF, CONTENT);
		String other = "11111111-2222-3333-4444-555555555555.pdf";
		Files.copy(fileOf(reference), fileOf(other));

		assertThatThrownBy(() -> storage.read(other)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored Proof of Payment cannot be read");
	}

	// Given a file that was truncated below the minimum size, and a reference that was never saved
	// When read
	// Then both fail with the same fixed message
	@Test
	void reqNfSec31_givenTruncatedOrUnknownReference_whenRead_thenFixedFailure() throws IOException {
		String reference = storage.save(ProofFileType.PDF, CONTENT);
		Files.write(fileOf(reference), new byte[] { 1, 2, 3 });

		assertThatThrownBy(() -> storage.read(reference)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored Proof of Payment cannot be read");
		assertThatThrownBy(() -> storage.read("11111111-2222-3333-4444-555555555555.pdf"))
				.isInstanceOf(IllegalStateException.class).hasMessage("Stored Proof of Payment cannot be read");
	}

	// Given the same bytes saved twice
	// When comparing the references and the files
	// Then the names differ, are server UUIDs, and so do the ciphertexts (random IV per file)
	@Test
	void reqNfSec31_givenSameContentTwice_whenSaved_thenDifferentNamesAndCiphertexts() throws IOException {
		String first = storage.save(ProofFileType.PDF, CONTENT);
		String second = storage.save(ProofFileType.PDF, CONTENT);

		assertThat(first).isNotEqualTo(second).matches(UUID_NAME);
		assertThat(second).matches(UUID_NAME);
		assertThat(Files.readAllBytes(fileOf(first))).isNotEqualTo(Files.readAllBytes(fileOf(second)));
	}

	// Given the same bytes saved twice
	// When the 12-byte IVs in the two files are compared
	// Then they differ and neither is all zero: the IV is random per file, not a constant (GCM must never reuse an IV)
	@Test
	void reqNfSec31_givenSameContentTwice_whenSaved_thenIvIsRandomAndDifferent() throws IOException {
		byte[] first = java.util.Arrays.copyOfRange(Files.readAllBytes(fileOf(storage.save(ProofFileType.PDF, CONTENT))), 1, 13);
		byte[] second = java.util.Arrays.copyOfRange(Files.readAllBytes(fileOf(storage.save(ProofFileType.PDF, CONTENT))), 1, 13);

		assertThat(first).isNotEqualTo(second).isNotEqualTo(new byte[12]);
		assertThat(second).isNotEqualTo(new byte[12]);
	}

	// Given a POSIX file system
	// When a file is saved
	// Then only its owner can read and write it (skipped where the file system has no POSIX permissions, such as Windows)
	@Test
	void reqNfSec31_givenPosixFileSystem_whenSaved_thenOwnerOnlyPermissions() throws IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(base.getFileSystem().supportedFileAttributeViews().contains("posix"));

		String reference = storage.save(ProofFileType.PDF, CONTENT);

		assertThat(java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(fileOf(reference))))
				.isEqualTo("rw-------");
	}

	// Given each file type
	// When saved
	// Then the reference carries the extension of the type decided from the bytes
	@Test
	void reqFuncDisb3_givenEachType_whenSaved_thenExtensionFromType() {
		assertThat(storage.save(ProofFileType.PDF, CONTENT)).endsWith(".pdf");
		assertThat(storage.save(ProofFileType.JPEG, CONTENT)).endsWith(".jpg");
		assertThat(storage.save(ProofFileType.PNG, CONTENT)).endsWith(".png");
	}

	// Given several saves
	// When listing everything under the temp root
	// Then every file is a "<uuid>.<ext>.enc" directly under the base directory, and no temporary file is left
	@Test
	void reqNfSec31_givenSaves_whenListingFiles_thenOnlyEncryptedFilesUnderBase() throws IOException {
		for (int i = 0; i < 5; i++) {
			storage.save(ProofFileType.PDF, CONTENT);
		}

		try (Stream<Path> all = Files.walk(temp)) {
			List<Path> files = all.filter(Files::isRegularFile).toList();
			assertThat(files).hasSize(5).allSatisfy(f -> {
				assertThat(f.getParent()).isEqualTo(base.toAbsolutePath().normalize());
				assertThat(f.getFileName().toString()).matches(UUID_NAME + "\\.enc");
			});
		}
	}

	// Given references that try to leave the base directory or are malformed
	// When read, or deleted
	// Then read fails with the fixed message and nothing outside the base is touched; delete is silent
	@Test
	void reqNfSec31_givenPathTraversalReferences_whenReadOrDeleted_thenRefusedAndOutsideUntouched() throws IOException {
		Path outside = temp.resolve("outside.pdf.enc");
		Files.write(outside, new byte[40]);

		for (String bad : new String[] { "../outside.pdf", "../../etc/passwd", "/etc/passwd", "a/b.pdf", "..", "",
				"11111111-2222-3333-4444-555555555555.pdf/../../outside.pdf", null }) {
			assertThatThrownBy(() -> storage.read(bad)).isInstanceOf(IllegalStateException.class)
					.hasMessage("Stored Proof of Payment cannot be read");
			assertThatCode(() -> storage.deleteQuietly(bad)).doesNotThrowAnyException();
		}
		assertThat(outside).exists();
	}

	// Given a saved file
	// When deleted twice, and a never-saved reference is deleted
	// Then the file is gone, nothing is thrown and nothing is returned
	@Test
	void reqNfRely55_givenSavedFile_whenDeletedTwice_thenIdempotentAndSilent() {
		String reference = storage.save(ProofFileType.PDF, CONTENT);

		storage.deleteQuietly(reference);
		storage.deleteQuietly(reference);
		storage.deleteQuietly("11111111-2222-3333-4444-555555555555.pdf");

		assertThat(fileOf(reference)).doesNotExist();
		assertThatThrownBy(() -> storage.read(reference)).isInstanceOf(IllegalStateException.class);
	}

	// Given a base directory that does not exist yet
	// When the storage is built
	// Then the directory is created
	@Test
	void reqNfSec31_givenMissingBaseDirectory_whenBuilt_thenCreated() {
		Path fresh = temp.resolve("a").resolve("b");

		new EncryptedFileProofStorage(new ProofStorageProperties(fresh.toString(), KEY, 10));

		assertThat(fresh).isDirectory();
	}

	// Given a storage opened with another key
	// When it reads a file written with the first key
	// Then it fails (the key is what protects the file)
	@Test
	void reqNfSec31_givenOtherKey_whenRead_thenFails() {
		String reference = storage.save(ProofFileType.PDF, CONTENT);
		String otherKey = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
		EncryptedFileProofStorage other = new EncryptedFileProofStorage(
				new ProofStorageProperties(base.toString(), otherKey, 1024));

		assertThatThrownBy(() -> other.read(reference)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored Proof of Payment cannot be read");
	}
}
