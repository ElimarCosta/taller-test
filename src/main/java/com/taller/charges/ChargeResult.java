package com.taller.charges;

/**
 * Outcome of a charge request: the charge itself plus whether this call actually
 * created it ({@code true}) or returned an existing one for a replayed
 * idempotency key ({@code false}). Lets the controller answer 201 vs 200.
 */
public record ChargeResult(Charge charge, boolean created) {}
