package vn.vfl.crm.service.push;

/**
 * Where tapping a push message opens, by notification event code. Mirrors {@code manXuLy} in
 * {@code frontend/src/features/thong-bao/api.ts}: change both together. Unknown events open the Mobile home.
 */
public final class PushLinks {

    private PushLinks() {}

    public static String forEvent(String event, long entityId) {
        if (event == null) return "/m";
        if (event.equals("duyet.yeu_cau_goi")) return "/hoi-vien/quan-ly?requestId=" + entityId;
        if (event.equals("goi.sap_het_han")) return "/tai-tuc";
        if (event.equals("hop_dong.tra_gop_qua_han")) return "/ban-hang/hop-dong?mo=" + entityId;
        if (event.startsWith("work_log.")) return "/m/work-log";
        if (event.startsWith("lead.")) return "/lead/cua-toi/lam-viec";
        if (event.startsWith("lich_pt.")) return "/lich-pt";
        if (event.equals("hoi_vien.lech") || event.equals("duyet.tam_khoa")) return "/hoi-vien";
        if (event.startsWith("duyet.giam_tay")) return "/ban-hang/duyet-giam";
        if (event.equals("duyet.ngay_bat_dau")) return "/ban-hang/hop-dong?mo=" + entityId;
        if (event.startsWith("duyet.hoan_tien")) return "/ban-hang/hoan-tien";
        if (event.equals("duyet.huy_phieu")) return "/ban-hang/giam-sat-ca";
        if (event.equals("duyet.doi_ten")) return "/khach-hang";
        return "/m";
    }
}
