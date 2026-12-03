package vn.vfl.crm.support;

import vn.vfl.crm.service.hr.PiiCipher;

import java.sql.SQLException;
import java.sql.Statement;

/**
 * Hotfix 03/12: contracts are refused for a customer whose personal profile is incomplete. Tests that
 * seed customers by SQL call this to give them every field a contract needs.
 */
public final class HoSoHopDongDayDu {

    private HoSoHopDongDayDu() {
    }

    public static void dien(Statement st, PiiCipher pii, long customerId) throws SQLException {
        String cccd = String.format("%012d", 790950000000L + customerId);
        st.executeUpdate("UPDATE customers SET"
                + " email = coalesce(email, 'kh" + customerId + "@example.test'),"
                + " gender = coalesce(gender, 'nam'),"
                + " date_of_birth = coalesce(date_of_birth, date '1995-08-15'),"
                + " address = coalesce(address, '12 Lê Lợi'),"
                + " identity_number_encrypted = '" + pii.maHoa(cccd) + "',"
                + " identity_lookup_hash = '" + pii.bam(cccd) + "',"
                + " profile_data = coalesce(profile_data, '{}'::jsonb) || '{\"ngayCapCccd\":\"2021-08-15\"}'::jsonb"
                + " WHERE id = " + customerId);
    }
}
