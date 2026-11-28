import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';
import 'staff_report_export.dart';

class RegulatoryReportScreen extends ConsumerWidget {
  const RegulatoryReportScreen({super.key, this.embedded = false});

  final bool embedded;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(regulatoryReportProvider);
    final body = async.when(
      loading: () => const ListSkeleton(),
      error: (error, _) => ErrorRetry(
        message: 'Could not load the regulatory report.',
        detail: '$error',
        onRetry: () => ref.invalidate(regulatoryReportProvider),
      ),
      data: (report) => _ReportBody(report: report),
    );
    if (embedded) return body;
    return Scaffold(
      appBar: AppBar(title: const Text('Regulatory report')),
      body: body,
    );
  }
}

class _ReportBody extends ConsumerStatefulWidget {
  const _ReportBody({required this.report});

  final RegulatoryReport report;

  @override
  ConsumerState<_ReportBody> createState() => _ReportBodyState();
}

class _ReportBodyState extends ConsumerState<_ReportBody> {
  bool _exporting = false;

  Future<void> _export({required bool pdf}) async {
    final session = ref.read(sessionProvider).asData?.value;
    if (session == null || !session.can('reports:view')) return;
    setState(() => _exporting = true);
    try {
      final report = StaffSummaryReport.fromRegulatory(
        session: session,
        regulatory: widget.report,
      );
      final exporter = StaffReportExporter();
      final bytes =
          pdf ? await exporter.buildA4Pdf(report) : exporter.buildExcel(report);
      final path = await exporter.saveAndShare(
        report: report,
        bytes: bytes,
        extension: pdf ? 'pdf' : 'xlsx',
        mimeType: pdf
            ? 'application/pdf'
            : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      );
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Report created: ${path.split('/').last}')),
        );
      }
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Could not export report: $error')),
        );
      }
    } finally {
      if (mounted) setState(() => _exporting = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final report = widget.report;
    final snapshot = report.report;
    final privacy = snapshot.dataProtection;
    return RefreshIndicator(
      onRefresh: () async => ref.invalidate(regulatoryReportProvider),
      child: ListView(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 28),
        children: [
          SectionCard(
            title: 'Regulatory snapshot',
            trailing: StatusChip(snapshot.complianceStatus),
            child: Column(children: [
              KeyValueRow('Reporting month', report.period),
              KeyValueRow('Generated', Fmt.dateTime(report.generatedAt)),
              const SizedBox(height: 4),
              Text(
                'This is a current SACCO snapshot labelled with the reporting month.',
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ]),
          ),
          SectionCard(
            title: 'Report exports',
            child: Wrap(
              spacing: 10,
              runSpacing: 10,
              children: [
                FilledButton.icon(
                  onPressed: _exporting ? null : () => _export(pdf: true),
                  icon: const Icon(Icons.picture_as_pdf_outlined),
                  label: const Text('Export A4 PDF'),
                ),
                OutlinedButton.icon(
                  onPressed: _exporting ? null : () => _export(pdf: false),
                  icon: const Icon(Icons.table_view_outlined),
                  label: const Text('Export Excel (.xlsx)'),
                ),
              ],
            ),
          ),
          _MetricSection(
            title: 'Membership and member funds',
            metrics: [
              _Metric(
                  'Members', '${snapshot.memberCount}', Icons.groups_outlined),
              _Metric('Active members', '${snapshot.activeMembers}',
                  Icons.verified_user_outlined),
              _Metric('Savings', Fmt.money(snapshot.savings),
                  Icons.savings_outlined),
              _Metric('Shares', Fmt.money(snapshot.shares),
                  Icons.pie_chart_outline),
              _Metric('Welfare', Fmt.money(snapshot.welfare),
                  Icons.volunteer_activism_outlined),
            ],
          ),
          _MetricSection(
            title: 'Loan portfolio',
            metrics: [
              _Metric('Portfolio', Fmt.money(snapshot.loanPortfolio),
                  Icons.account_balance_outlined),
              _Metric('Active loans', '${snapshot.activeLoans}',
                  Icons.receipt_long_outlined),
              _Metric('Loans at risk', Fmt.money(snapshot.loansAtRisk),
                  Icons.warning_amber_outlined),
              _Metric('PAR', '${snapshot.parPercent}%',
                  Icons.trending_down_outlined),
            ],
          ),
          SectionCard(
            title: 'Operations and controls',
            child: Column(children: [
              KeyValueRow('Posted expenses', Fmt.money(snapshot.expenseTotal)),
              KeyValueRow('Asset cost', Fmt.money(snapshot.assetCost)),
              KeyValueRow('Asset net book value',
                  Fmt.money(snapshot.assetNetBookValue)),
              KeyValueRow('Journal entries', '${snapshot.journalEntries}'),
              KeyValueRow('Unbalanced journals',
                  '${snapshot.unbalancedJournalEntries}'),
              KeyValueRow('Reconciliation exceptions',
                  '${snapshot.reconciliationExceptions}',
                  emphasize: snapshot.reconciliationExceptions > 0),
              KeyValueRow('Open complaints', '${snapshot.openComplaints}'),
              KeyValueRow('Open resolutions', '${snapshot.openResolutions}'),
            ]),
          ),
          SectionCard(
            title: 'Data protection evidence',
            trailing: StatusChip(privacy.evidenceStatus),
            child: Column(children: [
              KeyValueRow('Privacy requests', '${privacy.privacyRequests}'),
              KeyValueRow(
                  'Open privacy requests', '${privacy.openPrivacyRequests}',
                  emphasize: privacy.openPrivacyRequests > 0),
              KeyValueRow('Completed privacy requests',
                  '${privacy.completedPrivacyRequests}'),
              KeyValueRow('KYC documents', '${privacy.kycDocuments}'),
              KeyValueRow('KYC reviews due', '${privacy.kycDocumentsReviewDue}',
                  emphasize: privacy.kycDocumentsReviewDue > 0),
              KeyValueRow(
                  'KYC documents disposed', '${privacy.kycDocumentsDisposed}'),
              KeyValueRow(
                  'KYC storage actions', '${privacy.kycStorageActions}'),
            ]),
          ),
        ],
      ),
    );
  }
}

class _MetricSection extends StatelessWidget {
  const _MetricSection({required this.title, required this.metrics});

  final String title;
  final List<_Metric> metrics;

  @override
  Widget build(BuildContext context) => SectionCard(
        title: title,
        child: LayoutBuilder(builder: (context, constraints) {
          final columns = constraints.maxWidth >= 620 ? 3 : 2;
          return GridView.count(
            crossAxisCount: columns,
            shrinkWrap: true,
            physics: const NeverScrollableScrollPhysics(),
            mainAxisSpacing: 8,
            crossAxisSpacing: 8,
            childAspectRatio: columns == 3 ? 1.9 : 1.5,
            children: metrics
                .map((metric) => BalanceCard(
                      label: metric.label,
                      value: metric.value,
                      icon: metric.icon,
                      color: Theme.of(context).colorScheme.primary,
                    ))
                .toList(),
          );
        }),
      );
}

class _Metric {
  const _Metric(this.label, this.value, this.icon);

  final String label;
  final String value;
  final IconData icon;
}
