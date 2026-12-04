package xyz.om3lette.deadlines_api.services.notifications

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import xyz.om3lette.deadlines_api.data.notifications.repo.EventReminderRepository
import xyz.om3lette.deadlines_api.data.outbox.repo.OutboxRepository
import java.time.Instant

@Service
class NotificationService(
    private val eventReminderRepository: EventReminderRepository,
    private val outboxRepository: OutboxRepository
) {
    @Transactional
    fun enqueueScheduledReminders(batchSize: Int) {
        eventReminderRepository.findNotificationRecipientsAndInsertIntoOutbox(batchSize)
    }

    @Transactional
    fun notifyEventDueChanged(eventId: Long, oldDue: Instant, newDue: Instant) {
        if (oldDue == newDue) return

        outboxRepository.enqueueEventDueChanged(eventId, oldDue, newDue)
    }
}
