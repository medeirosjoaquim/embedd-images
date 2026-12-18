import ImageIO
import Photos
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// "Find Similar" in the share sheet: Photos → Share → ImgSim.
/// Embeds the shared photo and lists the most similar photos from the app's index.
@objc(ShareViewController)
final class ShareViewController: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad()
        let root = ShareRootView(
            loadImage: { [weak self] in await Self.loadSharedImage(self?.extensionContext) },
            close: { [weak self] in self?.extensionContext?.completeRequest(returningItems: nil) }
        )
        let host = UIHostingController(rootView: root)
        addChild(host)
        host.view.frame = view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host.view)
        host.didMove(toParent: self)
    }

    private static func loadSharedImage(_ context: NSExtensionContext?) async -> CGImage? {
        let items = (context?.inputItems as? [NSExtensionItem]) ?? []
        for provider in items.flatMap({ $0.attachments ?? [] })
        where provider.hasItemConformingToTypeIdentifier(UTType.image.identifier) {
            if let data = await loadData(provider), let image = downsample(data) { return image }
        }
        return nil
    }

    private static func loadData(_ provider: NSItemProvider) async -> Data? {
        await withCheckedContinuation { cont in
            _ = provider.loadDataRepresentation(forTypeIdentifier: UTType.image.identifier) { data, _ in
                cont.resume(returning: data)
            }
        }
    }

    /// Decode at small size with EXIF orientation applied (keeps memory low in the extension).
    private static func downsample(_ data: Data, maxPixel: Int = 512) -> CGImage? {
        guard let src = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let opts: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixel,
        ]
        return CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary)
    }
}

struct Match: Identifiable {
    let id: String
    let score: Float
    let asset: PHAsset
}

struct ShareRootView: View {
    let loadImage: () async -> CGImage?
    let close: () -> Void

    @State private var message: String? = "Reading photo…"
    @State private var busy = true
    @State private var query: UIImage?
    @State private var matches: [Match] = []
    @State private var preview: Match?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let query {
                        Image(uiImage: query).resizable().scaledToFill()
                            .frame(width: 120, height: 120).clipped().cornerRadius(8)
                    }
                    if let message {
                        HStack(spacing: 8) {
                            if busy { ProgressView() }
                            Text(message).foregroundStyle(.secondary)
                        }
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 105), spacing: 2)], spacing: 2) {
                        ForEach(matches) { m in
                            AssetThumbnail(asset: m.asset)
                                .overlay(alignment: .bottomLeading) {
                                    Text("\(m.score, specifier: "%.2f")").font(.caption2.bold())
                                        .padding(.horizontal, 4).background(.black.opacity(0.5))
                                        .foregroundStyle(.white).padding(3)
                                }
                                .onTapGesture { preview = m }
                        }
                    }
                }
                .padding()
            }
            .navigationTitle("Similar photos")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done", action: close) }
            .sheet(item: $preview) { m in AssetPreview(asset: m.asset).padding() }
        }
        .task { await run() }
    }

    private func fail(_ text: String) {
        message = text
        busy = false
    }

    private func run() async {
        guard let image = await loadImage() else { return fail("Couldn't read the shared photo.") }
        query = UIImage(cgImage: image)

        if PHPhotoLibrary.authorizationStatus(for: .readWrite) == .notDetermined {
            _ = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        }
        guard PhotoAccess.granted else { return fail("Open ImgSim and allow access to Photos first.") }
        guard let index = VectorIndex.load(), index.count > 0 else {
            return fail("No photos embedded yet. Open ImgSim and tap Embed.")
        }

        message = "Comparing with \(index.count) photos…"
        let found: [(id: String, score: Float)]? = await Task.detached(priority: .userInitiated) {
            guard let embedder = try? Embedder(), let q = try? embedder.embed([image]).first else { return nil }
            return index.nearest(q, k: 60)
        }.value
        guard let found else { return fail("The model failed to run.") }

        let assets = PHAsset.fetchAssets(withLocalIdentifiers: found.map(\.id), options: nil)
        var byId: [String: PHAsset] = [:]
        assets.enumerateObjects { a, _, _ in byId[a.localIdentifier] = a }
        matches = found.compactMap { f in byId[f.id].map { Match(id: f.id, score: f.score, asset: $0) } }
        message = matches.isEmpty ? "No similar photos found." : nil
        busy = false
    }
}
