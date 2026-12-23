import Foundation
import AuthenticationServices
import CryptoKit
import UIKit
import ComposeApp

/// Sign in with Apple natif : nonce brut envoyé à Supabase, SHA-256 du nonce envoyé à Apple.
final class SignInCoordinator: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    private var rawNonce = ""

    func start(provider: String) {
        if provider == "google" {
            IosBootstrap.shared.signInWithGoogleBrowser { _ in }
            return
        }
        rawNonce = Self.randomNonce()
        let request = ASAuthorizationAppleIDProvider().createRequest()
        request.requestedScopes = [.email]
        request.nonce = SHA256.hash(data: Data(rawNonce.utf8)).map { String(format: "%02x", $0) }.joined()
        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = self
        controller.presentationContextProvider = self
        controller.performRequests()
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithAuthorization authorization: ASAuthorization) {
        guard let credential = authorization.credential as? ASAuthorizationAppleIDCredential,
              let tokenData = credential.identityToken, let token = String(data: tokenData, encoding: .utf8) else { return }
        let code = credential.authorizationCode.flatMap { String(data: $0, encoding: .utf8) }
        IosBootstrap.shared.signInWithApple(idToken: token, rawNonce: rawNonce, authorizationCode: code) { _ in }
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {}

    func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first ?? ASPresentationAnchor()
    }

    private static func randomNonce(length: Int = 32) -> String {
        var bytes = [UInt8](repeating: 0, count: length)
        _ = SecRandomCopyBytes(kSecRandomDefault, length, &bytes)
        return bytes.map { String(format: "%02x", $0) }.joined()
    }
}
