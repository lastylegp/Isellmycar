import SwiftUI
import WebKit

/// WKWebView mit async-Helfern (laden, warten, JS auswerten)
@MainActor
final class WebEngine: NSObject, ObservableObject, WKNavigationDelegate {
    let web: WKWebView
    @Published var loading = false
    @Published var canGoBack = false
    var onFinish: ((WKWebView) -> Void)?

    override init() {
        let cfg = WKWebViewConfiguration()
        cfg.websiteDataStore = .default()
        cfg.allowsInlineMediaPlayback = true
        web = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 844), configuration: cfg)
        super.init()
        web.navigationDelegate = self
        web.allowsBackForwardNavigationGestures = true
    }

    func load(_ s: String) { if let u = URL(string: s) { load(u) } }
    func load(_ u: URL) { loading = true; web.load(URLRequest(url: u)) }

    func eval(_ js: String) async -> String? {
        await withCheckedContinuation { c in
            web.evaluateJavaScript(js) { r, _ in
                if let s = r as? String { c.resume(returning: s) }
                else if let b = r as? Bool { c.resume(returning: b ? "true" : "false") }
                else if let n = r as? NSNumber { c.resume(returning: n.stringValue) }
                else { c.resume(returning: nil) }
            }
        }
    }

    func waitLoaded(timeout: Double = 15) async {
        var t = 0.0
        while loading && t < timeout { try? await Task.sleep(nanoseconds: 200_000_000); t += 0.2 }
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) { loading = true }
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        loading = false; canGoBack = webView.canGoBack; onFinish?(webView)
    }
    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { loading = false }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { loading = false }

    /// App-Links (itms, intent …) blockieren – nur http/https im WebView
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
        let s = action.request.url?.scheme?.lowercased() ?? "https"
        return ["http", "https", "about", "blob", "data"].contains(s) ? .allow : .cancel
    }
}

struct WebViewHost: UIViewRepresentable {
    let engine: WebEngine
    func makeUIView(context: Context) -> WKWebView { engine.web }
    func updateUIView(_ v: WKWebView, context: Context) {}
}
