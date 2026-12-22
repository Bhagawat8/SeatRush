package app.seatrush.catalog;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile({"demo","showcase"})
class CalendarJob {
    private final JdbcClient db;
    CalendarJob(JdbcClient db) { this.db = db; }

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Kolkata")
    void refresh() { db.sql("SELECT fill_calendar()").query(Integer.class).single(); }
}
