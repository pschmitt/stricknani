package blue.anika.wolle.sync

import android.util.Log
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import blue.anika.wolle.data.errorreporting.ErrorReportingController
import blue.anika.wolle.data.errorreporting.SyncFailureClass
import blue.anika.wolle.data.errorreporting.SyncFailureKind
import blue.anika.wolle.data.errorreporting.SyncFailureReport
import blue.anika.wolle.data.errorreporting.SyncFailureReportSanitizer
import javax.inject.Inject

/** Sanitizes a handled replay failure, logs its cause and hands it to error reporting. */
class ErrorReportingReplayReporter
@Inject
constructor(private val errorReportingController: ErrorReportingController) :
    ReplayFailureReporter {
    override suspend fun report(
        mutation: PendingMutationEntity,
        failureClass: SyncFailureClass,
        httpStatus: Int,
        stackTrace: List<StackTraceElement>,
    ) {
        val safeReport =
            SyncFailureReportSanitizer.sanitize(
                SyncFailureReport(
                    kind = SyncFailureKind.QUEUED_WRITE,
                    operation =
                        if (mutation.operation.startsWith("${mutation.entityType}_"))
                            mutation.operation
                        else "${mutation.entityType}_${mutation.operation}",
                    failureClass = failureClass,
                    httpStatus = httpStatus,
                    stackTrace = stackTrace,
                )
            )
        Log.w(
            "SyncReplay",
            "Queued write handled: operation=${safeReport.operation}, " +
                "cause=${safeReport.failureClass.tagValue}, http=${safeReport.httpStatus}",
        )
        errorReportingController.reportSyncFailure(safeReport)
    }
}
