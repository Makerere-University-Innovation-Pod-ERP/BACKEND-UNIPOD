package org.unipod.unipoderpbackend.dto.operations;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record MediaRequestQuoteRequest(@NotNull UUID priceListItemId) {
}
