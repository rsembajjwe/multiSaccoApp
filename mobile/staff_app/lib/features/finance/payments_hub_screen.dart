import 'package:flutter/material.dart';

import '../reconciliation/reconciliation_screen.dart';

class PaymentsHubScreen extends StatelessWidget {
  const PaymentsHubScreen({super.key, required this.canManage});

  final bool canManage;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Match & reconcile')),
      body: ReconciliationScreen(embedded: true, canManage: canManage),
    );
  }
}
