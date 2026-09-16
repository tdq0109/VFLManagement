package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import java.util.List;

public interface MembershipFreezeRepository extends JpaRepository<MembershipFreeze, Long> {
    List<MembershipFreeze> findByMembershipId(Long membershipId);

    @Query("SELECT COUNT(f) FROM MembershipFreeze f WHERE f.membership.id = :mid AND f.status IN ('approved', 'active')")
    int countActiveFreezes(@Param("mid") Long membershipId);
}
