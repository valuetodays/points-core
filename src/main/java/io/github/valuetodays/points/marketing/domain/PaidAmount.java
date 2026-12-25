package io.github.valuetodays.points.marketing.domain;

/** Exact monetary input from a trusted payment fact; not an account balance. */
public record PaidAmount(String currency,int scale,long units) {}
