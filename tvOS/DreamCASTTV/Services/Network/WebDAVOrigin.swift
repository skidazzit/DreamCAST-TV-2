import Foundation

/// WebDAV authentication belongs to the configured server, not arbitrary hrefs
/// returned in a listing. Include scheme and effective port in the boundary.
nonisolated enum WebDAVOrigin {
    static func permits(_ destination: URL, from root: URL) -> Bool {
        guard let scheme = root.scheme?.lowercased(),
              scheme == "http" || scheme == "https",
              destination.scheme?.lowercased() == scheme,
              let host = root.host?.lowercased(),
              destination.host?.lowercased() == host,
              destination.user == nil, destination.password == nil else { return false }
        let defaultPort = scheme == "https" ? 443 : 80
        return (destination.port ?? defaultPort) == (root.port ?? defaultPort)
    }
}
