package vn.vfl.crm.dto.product;

/** Free transfer / upgrade / freeze uses of one membership or PT product (15/12/2026). */
public final class FreeServiceUsesViews {

    private FreeServiceUsesViews() {}

    /** The product's own numbers; null = follow the company setting. */
    public record Input(Integer transfer, Integer upgrade, Integer freeze) {}

    /**
     * {@code own}: the product's numbers (null = company setting); {@code company}: the company setting;
     * {@code applies}: false for products that are not a membership or PT package (they get no free uses).
     */
    public record View(String productId, boolean applies, Input own, Input company) {}
}
