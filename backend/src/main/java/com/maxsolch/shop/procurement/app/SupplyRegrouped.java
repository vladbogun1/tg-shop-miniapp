package com.maxsolch.shop.procurement.app;

import java.util.List;

/** What a command on several supplies answers: the one it was asked of and the others it changed or made. */
public record SupplyRegrouped(SupplyMutation supply, List<SupplyMutation> others) {
}
