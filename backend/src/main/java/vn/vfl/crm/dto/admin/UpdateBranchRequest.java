package vn.vfl.crm.dto.admin;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateBranchRequest {
    private String name;
    private String address;
    private String phone;
    private String timezone;
    private Boolean isActive;
}
