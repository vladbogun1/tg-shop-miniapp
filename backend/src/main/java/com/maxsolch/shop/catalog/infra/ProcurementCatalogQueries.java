package com.maxsolch.shop.catalog.infra;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/** The catalogue as a supply sees it: a few columns of every card, without the descriptions and the characteristics. */
@Repository
public class ProcurementCatalogQueries {

    private final EntityManager em;

    public ProcurementCatalogQueries(EntityManager em) {
        this.em = em;
    }

    /** {@code [id, title, active, archived, priceMinor, compareAtMinor, stock]}. */
    public List<Object[]> products() {
        return em.createQuery("select p.id, p.title, p.active, p.archived, p.priceMinor, p.compareAtMinor, p.stock from Product p order by p.id",
                Object[].class).getResultList();
    }

    /** {@code [productId, id, name, stock]}. */
    public List<Object[]> variants() {
        return em.createQuery("select v.product.id, v.id, v.name, v.stock from ProductVariant v order by v.sortOrder, v.id", Object[].class)
                .getResultList();
    }

    /** {@code [productId, url]}, the first picture first. */
    public List<Object[]> pictures(Collection<byte[]> productIds) {
        return em.createQuery("select i.product.id, i.url from ProductImage i where i.product.id in :ids order by i.sortOrder, i.id", Object[].class)
                .setParameter("ids", productIds).getResultList();
    }
}
