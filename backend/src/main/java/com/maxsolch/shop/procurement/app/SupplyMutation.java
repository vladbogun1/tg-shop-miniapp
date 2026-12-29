package com.maxsolch.shop.procurement.app;

import java.util.List;

/**
 * What a command answers, the first time and every time it is repeated. No money in it: it is kept with the event and given back
 * whatever rights the admin has by then.
 *
 * @param changed false — the supply was already so
 */
public record SupplyMutation(String id, long version, boolean changed, List<String> warnings) {
}
