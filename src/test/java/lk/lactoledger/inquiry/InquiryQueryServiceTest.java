package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.common.Page;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** No Spring context, no database. Role annotations are exercised in the integration test (proxy active). */
class InquiryQueryServiceTest {

	private final InquiryRepository repository = mock(InquiryRepository.class);
	private final InquiryQueryService service = new InquiryQueryService(repository);
	private final CallerScope center = new CenterScope("cx");

	private static InquiryRow row() {
		return new InquiryRow("i1", "fa", "cx", "private text", LocalDateTime.of(2026, 10, 1, 8, 0), "OPEN", null,
				null);
	}

	// Given an Inquiry the repository finds
	// When get is called
	// Then the row is returned
	@Test
	void reqFuncAuth3_givenFoundInquiry_whenGet_thenReturned() {
		when(repository.findById(center, "i1")).thenReturn(Optional.of(row()));
		assertThat(service.get(center, "i1").inquiryId()).isEqualTo("i1");
	}

	// Given an Inquiry the repository does not return (missing or out of scope)
	// When get is called
	// Then ResourceNotFoundException, whose message is the generic one
	@Test
	void reqFuncAuth3_givenNoRow_whenGet_thenResourceNotFound() {
		when(repository.findById(center, "other")).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.get(center, "other")).isInstanceOf(ResourceNotFoundException.class)
				.hasMessage("Resource not found");
	}

	// Given invalid paging values
	// When list is called
	// Then InvalidRequestException (mapped to the generic 400) and the repository is never reached
	@Test
	void reqNfSec33_givenInvalidPaging_whenList_thenInvalidRequestAndNoQuery() {
		int[][] bad = { { 0, 10 }, { -1, 10 }, { 1, 0 }, { 1, -5 }, { 1, 101 } };
		for (int[] b : bad) {
			assertThatThrownBy(() -> service.list(center, b[0], b[1])).isInstanceOf(InvalidRequestException.class)
					.hasMessage("Invalid request");
		}
		verify(repository, never()).findPage(center, 1, 101);
	}

	// Given the boundary paging values 1 and 100
	// When list is called
	// Then the repository is queried
	@Test
	void reqFuncAuth3_givenBoundaryPaging_whenList_thenRepositoryQueried() {
		Page<InquiryRow> page = new Page<>(List.of(row()), 1, 1, 100);
		when(repository.findPage(center, 1, 100)).thenReturn(page);
		assertThat(service.list(center, 1, 100)).isSameAs(page);
	}

	// Given the aggregate method
	// When called with AggregateScope it is delegated; with another scope the repository refuses
	// Then only AggregateScope yields counts
	@Test
	void reqFuncAuth4_givenAggregateMethod_whenCalled_thenOnlyAggregateScopeDelegated() {
		AggregateScope aggregate = new AggregateScope();
		when(repository.countByCollectionCenter(aggregate)).thenReturn(List.of(new CenterInquiryCount("cx", 2)));
		when(repository.countByCollectionCenter(center)).thenThrow(new AccessDeniedException("no"));
		assertThat(service.aggregateCounts(aggregate)).containsExactly(new CenterInquiryCount("cx", 2));
		assertThatThrownBy(() -> service.aggregateCounts(center)).isInstanceOf(AccessDeniedException.class);
	}

	// Given an InquiryRow
	// When printed
	// Then the inquiry text is not shown
	@Test
	void reqNfSec33_givenInquiryRow_whenPrinted_thenNoText() {
		assertThat(row().toString()).doesNotContain("private text");
	}
}
