package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.ContractDocument;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface ContractDocumentRepository extends JpaRepository<ContractDocument, Long> {

    /** Bản {@code issued} hoặc {@code signed} — mỗi loại tối đa một ({@code uq_contract_documents_kind}). */
    Optional<ContractDocument> findByTenantIdAndContractIdAndKind(Long tenantId, Long contractId, String kind);

    /**
     * Các bản của CHÍNH hợp đồng (không gồm tệp phụ lục), cũ trước — KHÔNG kèm nội dung tệp.
     *
     * <p>Projection chứ không phải entity: {@code @Basic(LAZY)} trên {@code content} chỉ lười
     * khi có bytecode enhancement, mà dự án không bật. Nạp entity ở đây là kéo cả tệp PDF về
     * chỉ để vẽ một dòng trên màn chi tiết.
     */
    List<TomTat> findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(Long tenantId, Long contractId);

    /** Bản đã ký của một phụ lục (tối đa một — {@code ux_contract_documents_addendum}). */
    Optional<ContractDocument> findByTenantIdAndAddendumId(Long tenantId, Long addendumId);

    interface TomTat {
        Long getId();

        String getKind();

        String getFileName();

        Integer getSizeBytes();

        String getSha256();

        Boolean getReprinted();

        OffsetDateTime getCreatedAt();
    }
}
