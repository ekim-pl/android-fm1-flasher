// Short-lived team API token. stdout is captured by ios_release.py only.
import CryptoKit
import Foundation

func encoded(_ data: Data) -> String {
    data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
}

let env = ProcessInfo.processInfo.environment
let now = Int(Date().timeIntervalSince1970)
let header = try JSONSerialization.data(withJSONObject: ["alg": "ES256", "kid": env["ASC_KEY_ID"]!, "typ": "JWT"])
let payload: [String: Any] = ["iss": env["ASC_ISSUER_ID"]!, "iat": now, "exp": now + 300, "aud": "appstoreconnect-v1"]
let body = try encoded(header) + "." + encoded(JSONSerialization.data(withJSONObject: payload))
let pem = try String(contentsOfFile: env["ASC_KEY_PATH"]!, encoding: .utf8)
let key = try P256.Signing.PrivateKey(pemRepresentation: pem)
let signature = try key.signature(for: Data(body.utf8))
print(body + "." + encoded(signature.rawRepresentation))
