package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.ContractAddendum;

import java.util.List;
import java.util.Optional;

public interface ContractAddendumRepository extends JpaRepository<ContractAddendum, Long> {

    Optional<ContractAddendum> findByTenantIdAndId(Long tenantId, Long id);

    /** Mỗi yêu cầu thay đổi sinh tối đa một phụ lục ({@code ux_contract_addenda_change_request}). */
    Optional<ContractAddendum> findByTenantIdAndChangeRequestId(Long tenantId, Long changeRequestId);

    List<ContractAddendum> findByTenantIdAndContractIdOrderByIdAsc(Long tenantId, Long contractId);

    long countByTenantIdAndContractId(Long tenantId, Long contractId);
}
