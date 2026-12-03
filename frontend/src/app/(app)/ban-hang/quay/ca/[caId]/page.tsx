import { ShiftReportScreen } from '@/features/ban-hang-quay';

/* Shift report shown right after a shift is closed, so the cashier can take a screenshot of it. */
export default async function Page({ params }: { params: Promise<{ caId: string }> }) {
  const { caId } = await params;
  return (
    <div className="p-6">
      <ShiftReportScreen caId={caId} />
    </div>
  );
}
