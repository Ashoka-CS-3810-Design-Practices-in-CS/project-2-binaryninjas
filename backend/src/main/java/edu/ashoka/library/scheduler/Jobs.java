package edu.ashoka.library.scheduler;

import edu.ashoka.library.analytics.SummaryJob;
import edu.ashoka.library.circulation.CirculationService;
import edu.ashoka.library.holds.HoldService;
import edu.ashoka.library.media.MediaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Jobs {
    private static final Logger log = LoggerFactory.getLogger(Jobs.class);
    private final HoldService holds;
    private final SummaryJob summary;
    private final CirculationService circulation;
    private final MediaService media;

    public Jobs(HoldService holds, SummaryJob summary, CirculationService circulation, MediaService media) {
        this.holds = holds; this.summary = summary; this.circulation = circulation; this.media = media;
    }

    /** N1: hold expiry every 15 minutes (idempotent). */
    @Scheduled(cron = "0 */15 * * * *", zone = "Asia/Kolkata")
    public void expireHolds() {
        int n = holds.expireDue();
        if (n > 0) log.info("Expired {} ready hold(s)", n);
    }

    /** N7: nightly summary refresh at 02:00, plus due/overdue reminders and orphaned cover clean-up. */
    @Scheduled(cron = "0 0 2 * * *", zone = "Asia/Kolkata")
    public void nightly() {
        summary.run();
        log.info("Sent {} loan reminder(s)", circulation.sendReminders());
        log.info("Cleaned {} orphaned upload(s)", media.cleanup());
    }
}
