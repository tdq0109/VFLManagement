import { MobileHomeScreen } from '@/features/mobile-home';

/* Start page of the installed Mobile app (manifest start_url). Thin server component; the screen (with its own
   greeting header) lives in features/mobile-home. */
export default function Page() {
  return (
    <div className="p-6 max-md:p-4">
      <MobileHomeScreen />
    </div>
  );
}
