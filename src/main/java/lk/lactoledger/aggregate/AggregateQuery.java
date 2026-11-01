package lk.lactoledger.aggregate;

import lk.lactoledger.common.PageParams;

/** A validated aggregate request: the period and which page of Collection Centers to return. */
public record AggregateQuery(AggregatePeriod period, PageParams page) {
}
