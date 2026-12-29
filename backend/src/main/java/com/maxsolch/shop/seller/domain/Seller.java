package com.maxsolch.shop.seller.domain;

/**
 * A legal seller (ФОП) the shop trades through: its orders are shipped from its Nova Poshta cabinet (same id) and its
 * turnover is counted apart.
 *
 * @param share weight in the split «по обороту»; 0 = takes no part
 * @param main  new orders are its own while the rule is {@link SellerRule#FIXED}, or when nobody else can take them
 */
public record Seller(String id, String name, int share, boolean main) {
}
