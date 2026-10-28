package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.CreditNote;

public interface CreditNoteRepository extends JpaRepository<CreditNote, Long> {
}
