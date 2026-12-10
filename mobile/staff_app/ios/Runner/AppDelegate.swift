import Flutter
import UIKit

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    guard let registrar = engineBridge.pluginRegistry.registrar(
      forPlugin: "StaffAppInfo"
    ) else {
      return
    }
    let channel = FlutterMethodChannel(
      name: "com.methaltech.sacco_staff_app/app_info",
      binaryMessenger: registrar.messenger()
    )
    channel.setMethodCallHandler { call, result in
      guard call.method == "getBuildNumber" else {
        result(FlutterMethodNotImplemented)
        return
      }
      let buildNumber = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String
      result(Int(buildNumber ?? "0") ?? 0)
    }

    let reportChannel = FlutterMethodChannel(
      name: "com.methaltech.sacco_staff_app/report_files",
      binaryMessenger: registrar.messenger()
    )
    reportChannel.setMethodCallHandler { [weak self] call, result in
      guard call.method == "saveAndShare",
            let arguments = call.arguments as? [String: Any],
            let bytes = arguments["bytes"] as? FlutterStandardTypedData,
            let fileName = arguments["fileName"] as? String else {
        result(FlutterMethodNotImplemented)
        return
      }
      do {
        let safeName = URL(fileURLWithPath: fileName).lastPathComponent
        let directory = FileManager.default.temporaryDirectory
          .appendingPathComponent("tereka-reports", isDirectory: true)
        try FileManager.default.createDirectory(
          at: directory,
          withIntermediateDirectories: true
        )
        let fileUrl = directory.appendingPathComponent(safeName)
        try bytes.data.write(to: fileUrl, options: .atomic)
        DispatchQueue.main.async {
          guard let controller = self?.window?.rootViewController else {
            result(FlutterError(code: "NO_VIEW_CONTROLLER", message: "Report sharing is unavailable.", details: nil))
            return
          }
          let share = UIActivityViewController(activityItems: [fileUrl], applicationActivities: nil)
          if let popover = share.popoverPresentationController {
            popover.sourceView = controller.view
            popover.sourceRect = CGRect(x: controller.view.bounds.midX, y: controller.view.bounds.midY, width: 0, height: 0)
          }
          controller.present(share, animated: true)
          result(fileUrl.path)
        }
      } catch {
        result(FlutterError(code: "REPORT_WRITE_FAILED", message: "The report file could not be created.", details: nil))
      }
    }
  }
}
