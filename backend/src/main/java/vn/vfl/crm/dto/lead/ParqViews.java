package vn.vfl.crm.dto.lead;

import java.util.List;

/** PAR-Q (physical activity readiness) form of a customer, read and confirmed from the lead screen. */
public final class ParqViews {

    private ParqViews() {}

    /** State of the latest form; shown on the lead without exposing the answers. */
    public record Summary(boolean valid, boolean hasRisk, String confirmedAt, String expiresAt) {}

    /** The latest form in full. All fields are null when the customer has never confirmed one. */
    public record Form(Summary summary, List<Boolean> answers, String signature, String recordedByName) {}

    /** {@code answers}: seven items in question order, true = "Có". */
    public record Confirm(List<Boolean> answers, Boolean confirmed, Boolean riskAcknowledged, String signature) {}
}
