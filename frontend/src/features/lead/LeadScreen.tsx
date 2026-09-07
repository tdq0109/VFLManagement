'use client';

import { useMemo, useState } from 'react';
import { toast } from '@/components/ui';
import { LeadSubNav, type SubNavTab } from './components/LeadSubNav';
import { LeadFilterBar } from './components/LeadFilterBar';
import { LeadMasterTable } from './components/LeadMasterTable';
import { LeadDetailSidePanel } from './components/LeadDetailSidePanel';
import { ThemLeadDrawer } from './components/ThemLeadDrawer';
import { INITIAL_MOCK_LEADS } from './mockData';
import type { BoLocLead, Lead } from './types';

export function LeadScreen() {
  const [activeTab, setActiveTab] = useState<SubNavTab>('lead');
  const [leads, setLeads] = useState<Lead[]>(INITIAL_MOCK_LEADS);
  const [filters, setFilters] = useState<BoLocLead>({ locThongMinh: 'tat-ca' });
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [activeLeadId, setActiveLeadId] = useState<string | null>(null);
  const [openThemLead, setOpenThemLead] = useState(false);

  // Lọc leads theo các tiêu chí
  const filteredLeads = useMemo(() => {
    return leads.filter((lead) => {
      // 1. Search text
      if (filters.search) {
        const q = filters.search.toLowerCase().trim();
        const matchTen = lead.hoTen.toLowerCase().includes(q);
        const matchSdt = lead.sdt.includes(q);
        const matchEmail = lead.email?.toLowerCase().includes(q) ?? false;
        if (!matchTen && !matchSdt && !matchEmail) return false;
      }
      // 2. Giai đoạn
      if (filters.giaiDoan && lead.giaiDoan !== filters.giaiDoan) return false;
      // 3. Location / CLB
      if (filters.locationId && lead.locationId !== filters.locationId) return false;
      // 4. Nhân viên
      if (filters.nhanVienId && lead.nhanVienPhuTrachId !== filters.nhanVienId) return false;
      // 5. Vùng
      if (filters.vung) {
        const v = filters.vung.toLowerCase().trim();
        const matchClb = lead.clbTen?.toLowerCase().includes(v) ?? false;
        if (!matchClb) return false;
      }
      // 6. Lọc thông minh
      if (filters.locThongMinh) {
        if (filters.locThongMinh === 'thieu-sdt' && lead.sdt) return false;
        if (filters.locThongMinh === 'chua-gan-nv' && lead.nhanVienPhuTrachId) return false;
        if (filters.locThongMinh === 'chua-gan-clb' && lead.locationId) return false;
      }

      return true;
    });
  }, [leads, filters]);

  const activeLead = useMemo(() => {
    return leads.find((l) => l.id === activeLeadId) ?? null;
  }, [leads, activeLeadId]);

  function handleToggleSelect(id: string) {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((i) => i !== id) : [...prev, id],
    );
  }

  function handleSelectAll(checked: boolean) {
    if (checked) {
      setSelectedIds(filteredLeads.map((l) => l.id));
    } else {
      setSelectedIds([]);
    }
  }

  function handleUpdateLead(updated: Lead) {
    setLeads((prev) => prev.map((l) => (l.id === updated.id ? updated : l)));
  }

  function handleThemLead(newLead: Lead) {
    setLeads((prev) => [newLead, ...prev]);
    setActiveLeadId(newLead.id);
    toast.ok(`Đã thêm lead ${newLead.hoTen} thành công!`);
  }

  function handleLoc() {
    toast.ok(`Đã áp dụng bộ lọc: ${filteredLeads.length} kết quả`);
  }

  function handleNhapExcel() {
    toast.ok('Mở tính năng nhập Lead từ file Excel');
  }

  return (
    <div className="space-y-4 p-2 bg-[#F8FAFC]/50 min-h-screen">
      {/* 1. Sub-nav on top */}
      <LeadSubNav activeTab={activeTab} onSelectTab={setActiveTab} />

      {/* 2. Filter bar (2 tiers) + + Lead mới */}
      <LeadFilterBar
        value={filters}
        onChange={setFilters}
        onThemLead={() => setOpenThemLead(true)}
        onLoc={handleLoc}
        onNhapExcel={handleNhapExcel}
      />

      {/* 3. Bảng Master Table luôn full width */}
      <div className="w-full">
        <LeadMasterTable
          leads={filteredLeads}
          selectedIds={selectedIds}
          activeLeadId={activeLeadId}
          onToggleSelect={handleToggleSelect}
          onSelectAll={handleSelectAll}
          onSelectLead={(lead) => setActiveLeadId(lead.id)}
        />
      </div>

      {/* 4. Panel Chi tiết Lead - Đè lên phần chính khi bấm vào dòng */}
      {activeLead ? (
        <LeadDetailSidePanel
          lead={activeLead}
          onClose={() => setActiveLeadId(null)}
          onUpdateLead={handleUpdateLead}
        />
      ) : null}

      {/* Drawer Tiếp nhận Lead mới */}
      <ThemLeadDrawer
        open={openThemLead}
        onClose={() => setOpenThemLead(false)}
        onThem={handleThemLead}
      />
    </div>
  );
}
