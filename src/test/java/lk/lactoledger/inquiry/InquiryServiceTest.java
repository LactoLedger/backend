package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.farmer.FarmerDetail;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

/** No Spring context, no database. The role annotations are exercised in the integration tests (proxy active). */
class InquiryServiceTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 15, 12, 0, 0);

	private final InquiryWriteRepository writes = mock(InquiryWriteRepository.class);
	private final InquiryRepository reads = mock(InquiryRepository.class);
	private final FarmerCCService farmers = mock(FarmerCCService.class);
	private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
	private final Clock clock = Clock.fixed(Instant.parse("2026-10-15T12:00:00.987654Z"), ZoneOffset.UTC);
	private final InquiryService service = new InquiryService(writes, reads, farmers, events, clock);
	private final CallerScope farmerScope = new FarmerScope("fa");
	private final CallerScope centerScope = new CenterScope("cx");

	private static InquiryRow row(String status, String reply) {
		return new InquiryRow("i1", "fa", "cx", "question", NOW, status, reply, reply == null ? null : NOW);
	}

	private static FarmerDetail detail() {
		return new FarmerDetail("fa", "cx", "0771234567", PhoneType.FEATURE_PHONE, null, true, null, true, null, null,
				false, false);
	}

	// Given a valid text with padding
	// When submit is called
	// Then the same scope reaches the write repository with the trimmed text and the clock time cut to the second, then
	//      the row is read back with the same scope and returned
	@Test
	void reqFuncPortal6_givenValidText_whenSubmit_thenInsertThenReadBackWithSameScope() {
		InquiryRow stored = row("OPEN", null);
		when(writes.insertForFarmer(farmerScope, "question", NOW)).thenReturn("i1");
		when(reads.findById(farmerScope, "i1")).thenReturn(Optional.of(stored));

		assertThat(service.submit(farmerScope, "  question  ")).isSameAs(stored);

		InOrder order = inOrder(writes, reads);
		order.verify(writes).insertForFarmer(farmerScope, "question", NOW);
		order.verify(reads).findById(farmerScope, "i1");
		verifyNoInteractions(events, farmers);
	}

	// Given blank, null and over-long text
	// When submit is called
	// Then the matching exception and no repository, Farmer read or event is touched
	@Test
	void reqFuncPortal6_givenInvalidText_whenSubmit_thenRejectedBeforeAnyRepositoryCall() {
		assertThatThrownBy(() -> service.submit(farmerScope, "  ")).isInstanceOf(InquiryTextRequiredException.class);
		assertThatThrownBy(() -> service.submit(farmerScope, null)).isInstanceOf(InquiryTextRequiredException.class);
		assertThatThrownBy(() -> service.submit(farmerScope, "a".repeat(1001)))
				.isInstanceOf(InvalidRequestException.class);

		verifyNoInteractions(writes, reads, farmers, events);
	}

	// Given a reply that records one row
	// When reply is called
	// Then the order is: compare-and-set, read the row, read the Farmer's mobile number, publish; the event carries the
	//      Inquiry id, Farmer id, mobile number and the trimmed reply; the scope is passed unchanged to all three reads
	@Test
	void reqFuncPortal8_givenOneRowChanged_whenReply_thenStepsInOrderAndOneEventPublished() {
		InquiryRow replied = row("REPLIED", "Friday");
		when(writes.recordReply(centerScope, "i1", "Friday", NOW)).thenReturn(1);
		when(reads.findById(centerScope, "i1")).thenReturn(Optional.of(replied));
		when(farmers.getFarmer(centerScope, "fa")).thenReturn(detail());

		assertThat(service.reply(centerScope, "i1", "  Friday ")).isSameAs(replied);

		InOrder order = inOrder(writes, reads, farmers, events);
		order.verify(writes).recordReply(centerScope, "i1", "Friday", NOW);
		order.verify(reads).findById(centerScope, "i1");
		order.verify(farmers).getFarmer(centerScope, "fa");
		order.verify(events).publishEvent(new InquiryReplySubmittedEvent("i1", "fa", "0771234567", "Friday"));
		verify(events, org.mockito.Mockito.times(1)).publishEvent(any(Object.class));
	}

	// Given recordReply changed no row and the Inquiry is not visible to the caller
	// When reply is called
	// Then ResourceNotFoundException (404), no Farmer read and no event
	@Test
	void reqFuncPortal8_givenZeroRowsAndInquiryNotVisible_whenReply_thenNotFoundAndNoEvent() {
		when(writes.recordReply(centerScope, "i1", "r", NOW)).thenReturn(0);
		when(reads.findById(centerScope, "i1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.reply(centerScope, "i1", "r")).isInstanceOf(ResourceNotFoundException.class);

		verifyNoInteractions(farmers, events);
	}

	// Given recordReply changed no row and the Inquiry is visible and replied
	// When reply is called
	// Then InquiryAlreadyRepliedException (409), no Farmer read and no event
	@Test
	void reqFuncPortal8_givenZeroRowsAndInquiryReplied_whenReply_thenConflictAndNoEvent() {
		when(writes.recordReply(centerScope, "i1", "r", NOW)).thenReturn(0);
		when(reads.findById(centerScope, "i1")).thenReturn(Optional.of(row("REPLIED", "earlier")));

		assertThatThrownBy(() -> service.reply(centerScope, "i1", "r")).isInstanceOf(InquiryAlreadyRepliedException.class);

		verifyNoInteractions(farmers, events);
	}

	// Given invalid reply text
	// When reply is called
	// Then the matching exception, and no repository, Farmer read or event is touched
	@Test
	void reqFuncPortal8_givenInvalidReplyText_whenReply_thenRejectedBeforeAnyRepositoryCall() {
		assertThatThrownBy(() -> service.reply(centerScope, "i1", " ")).isInstanceOf(ReplyTextRequiredException.class);
		assertThatThrownBy(() -> service.reply(centerScope, "i1", null)).isInstanceOf(ReplyTextRequiredException.class);
		assertThatThrownBy(() -> service.reply(centerScope, "i1", "z".repeat(1001)))
				.isInstanceOf(InvalidRequestException.class);

		verifyNoInteractions(writes, reads, farmers, events);
	}

	// Given a reply recorded but the Farmer cannot be read
	// When reply is called
	// Then the exception propagates (the transaction rolls back) and no event is published
	@Test
	void reqFuncSms6_givenFarmerReadFails_whenReply_thenNoEventPublished() {
		when(writes.recordReply(centerScope, "i1", "r", NOW)).thenReturn(1);
		when(reads.findById(centerScope, "i1")).thenReturn(Optional.of(row("REPLIED", "r")));
		when(farmers.getFarmer(centerScope, "fa")).thenThrow(new ResourceNotFoundException());

		assertThatThrownBy(() -> service.reply(centerScope, "i1", "r")).isInstanceOf(ResourceNotFoundException.class);

		verify(events, never()).publishEvent(any(Object.class));
	}

	// Given a recorded row that cannot be read back (it was removed meanwhile)
	// When submit is called
	// Then ResourceNotFoundException
	@Test
	void reqFuncPortal6_givenRowNotReadable_whenSubmit_thenNotFound() {
		when(writes.insertForFarmer(farmerScope, "q", NOW)).thenReturn("i1");
		when(reads.findById(farmerScope, "i1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.submit(farmerScope, "q")).isInstanceOf(ResourceNotFoundException.class);
	}

	// Given the exceptions and the event and row records
	// When printed
	// Then fixed texts and no text, reply or mobile number
	@Test
	void reqNfSec33_givenMessagesAndRecords_whenPrinted_thenFixedWordsOnly() {
		assertThat(new InquiryTextRequiredException().getMessage()).isEqualTo("Inquiry text is required");
		assertThat(new ReplyTextRequiredException().getMessage()).isEqualTo("Reply text is required");
		assertThat(new InquiryAlreadyRepliedException().getMessage()).isEqualTo("Inquiry already replied");
		assertThat(new InquiryReplySubmittedEvent("i1", "fa", "0771234567", "secret").toString())
				.isEqualTo("InquiryReplySubmittedEvent");
		assertThat(row("REPLIED", "secret reply").toString()).doesNotContain("secret", "question");
		assertThat(InquiryStatus.valueOf("OPEN")).isEqualTo(InquiryStatus.OPEN);
		assertThat(InquiryStatus.values()).containsExactly(InquiryStatus.OPEN, InquiryStatus.REPLIED);
	}
}
