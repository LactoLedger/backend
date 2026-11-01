package lk.lactoledger.aggregate;

import lk.lactoledger.common.Page;

/** A report body plus the page of Collection Centers it contains, for {@code ApiResponse.ok(data, page)}. */
public record PagedReport<R>(R body, Page<?> paging) {
}
