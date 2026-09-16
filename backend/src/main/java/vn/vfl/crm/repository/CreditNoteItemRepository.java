package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.CreditNoteItem;

public interface CreditNoteItemRepository extends JpaRepository<CreditNoteItem, Long> {
}
