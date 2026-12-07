package vn.vfl.crm.dto.lichpt;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import vn.vfl.crm.dto.common.Paged;

import java.math.BigDecimal;
import java.util.List;

/** Customer confirmation and rating of PT sessions. */
public final class PtReviewViews {

    private PtReviewViews() {}

    /** Sent by the customer app. Ratings are 1–5 and optional, so is the comment. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Confirm(Integer sessionRating, Integer coachRating, String comment) {}

    /** Averages are null when nobody gave that rating. */
    public record CoachSummary(String coachId, String coachName, long confirmed,
                               BigDecimal averageSessionRating, BigDecimal averageCoachRating) {}

    public record Review(String bookingId, String startsAt, String coachName, String customerName,
                         String locationName, Integer sessionRating, Integer coachRating, String comment,
                         String confirmedAt) {}

    /**
     * {@code canReadReviews} false = the viewer only gets their own averages as a coach and {@code reviews}
     * stays empty.
     */
    public record Report(boolean canReadReviews, List<CoachSummary> coaches, Paged<Review> reviews) {}
}
