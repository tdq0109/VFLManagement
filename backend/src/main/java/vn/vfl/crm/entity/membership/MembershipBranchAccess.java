package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;

@Entity
@Table(name = "membership_branch_access",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "membership_id", "branch_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class MembershipBranchAccess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "membership_id", nullable = false)
    private Membership membership;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;
}
