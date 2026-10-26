package lk.lactoledger.db;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.test.context.TestPropertySource;

/**
 * The inert, fake application settings shared by the MockMvc base and the real-container base (ADR-0013 D5). The DB_*
 * values only satisfy application.yml; the container's connection details override them. No real secrets are used.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@TestPropertySource(properties = {
		"DB_URL=jdbc:mysql://placeholder.invalid:3306/placeholder",
		"DB_USERNAME=placeholder",
		"DB_PASSWORD=placeholder",
		"CORS_ORIGIN=http://localhost:5173",
		"JWT_SECRET=test-only-fake-jwt-secret-32-bytes-minimum",
		"BANK_ACCOUNT_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"PII_ENCRYPTION_KEY=" + PiiFixtures.ENCRYPTION_KEY,
		"PII_BLIND_INDEX_KEY=" + PiiFixtures.BLIND_INDEX_KEY,
		"PROOF_STORAGE_DIR=target/test-proofs",
		"PROOF_ENCRYPTION_KEY=ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=",
		"NOTIFY_LK_USER_ID=test-user",
		"NOTIFY_LK_API_KEY=test-api-key",
		"NOTIFY_LK_SENDER_ID=test-sender",
		"PRICING_BASE_RATE_PER_LITER=90.00",
		"PRICING_FAT_TIER_0_MIN=0.0",
		"PRICING_FAT_TIER_0_MULTIPLIER=0.90",
		"PRICING_FAT_TIER_1_MIN=3.0",
		"PRICING_FAT_TIER_1_MULTIPLIER=0.95",
		"PRICING_FAT_TIER_2_MIN=3.5",
		"PRICING_FAT_TIER_2_MULTIPLIER=1.00",
		"PRICING_FAT_TIER_3_MIN=4.0",
		"PRICING_FAT_TIER_3_MULTIPLIER=1.08",
		"PRICING_SNF_TIER_0_MIN=0.0",
		"PRICING_SNF_TIER_0_MULTIPLIER=0.90",
		"PRICING_SNF_TIER_1_MIN=8.0",
		"PRICING_SNF_TIER_1_MULTIPLIER=0.97",
		"PRICING_SNF_TIER_2_MIN=8.5",
		"PRICING_SNF_TIER_2_MULTIPLIER=1.00",
		"PRICING_SNF_TIER_3_MIN=9.0",
		"PRICING_SNF_TIER_3_MULTIPLIER=1.05"
})
public @interface FakeApplicationEnvironment {
}
