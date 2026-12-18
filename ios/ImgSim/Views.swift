import Photos
import PhotosUI
import SwiftUI

struct ContentView: View {
    var body: some View {
        TabView {
            IndexView()
                .tabItem { Label("Index", systemImage: "square.stack.3d.up") }
            SearchView()
                .tabItem { Label("Search", systemImage: "magnifyingglass") }
            GroupsView()
                .tabItem { Label("Groups", systemImage: "square.grid.3x3.square") }
        }
    }
}

// MARK: - Index tab

struct IndexView: View {
    @EnvironmentObject var model: AppModel
    @State private var confirmReset = false

    var body: some View {
        NavigationStack {
            List {
                if !model.hasAccess {
                    Section {
                        if model.auth == .notDetermined {
                            Button("Allow access to Photos") { Task { await model.requestAccess() } }
                        } else {
                            Text("Photo access is off. Enable it in Settings → Privacy & Security → Photos → ImgSim.")
                        }
                    }
                }
                Section("Library") {
                    LabeledContent("Photos", value: "\(model.totalPhotos)")
                    LabeledContent("Embedded", value: "\(model.embedded)")
                    if model.failed > 0 { LabeledContent("Couldn't load", value: "\(model.failed)") }
                    if model.totalPhotos > 0 {
                        ProgressView(value: Double(min(model.embedded + model.failed, model.totalPhotos)),
                                     total: Double(model.totalPhotos))
                    }
                    if model.isIndexing && model.rate > 0 {
                        let eta = Double(model.remaining) / model.rate
                        Text("\(model.rate, specifier: "%.1f") photos/s · about \(Self.format(eta)) left")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Section {
                    if model.isIndexing {
                        Button("Pause", role: .destructive) { model.stopIndexing() }
                    } else {
                        Button(model.remaining > 0 ? "Embed \(model.remaining) photos" : "All photos embedded") {
                            model.startIndexing()
                        }
                        .disabled(model.remaining == 0 || !model.hasAccess)
                    }
                } footer: {
                    Text("Everything runs on this iPhone. Keep the app open (the screen stays on); if you leave, iOS continues later while the phone is charging. Progress is saved continuously.")
                }
                if !model.status.isEmpty {
                    Section("Status") { Text(model.status).font(.footnote) }
                }
                Section {
                    Button("Reset index", role: .destructive) { confirmReset = true }
                        .disabled(model.isIndexing)
                }
            }
            .navigationTitle("ImgSim")
            .confirmationDialog("Delete all embeddings? Your photos are not touched.",
                                isPresented: $confirmReset, titleVisibility: .visible) {
                Button("Reset index", role: .destructive) { model.resetIndex() }
            }
            .refreshable { await model.refreshLibrary() }
        }
    }

    static func format(_ seconds: Double) -> String {
        let f = DateComponentsFormatter()
        f.allowedUnits = seconds >= 3600 ? [.hour, .minute] : [.minute, .second]
        f.unitsStyle = .abbreviated
        return f.string(from: seconds) ?? "-"
    }
}

// MARK: - Groups tab

struct GroupsView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        NavigationStack {
            List {
                Section {
                    VStack(alignment: .leading) {
                        Text("Similarity ≥ \(model.threshold, specifier: "%.2f")")
                        Slider(value: $model.threshold, in: 0.5...0.99, step: 0.01) { editing in
                            if !editing { model.regroup() }
                        }
                    }
                    Picker("Taken within", selection: $model.windowHours) {
                        Text("Any time").tag(0.0)
                        Text("1 minute").tag(1.0 / 60)
                        Text("1 hour").tag(1.0)
                        Text("1 day").tag(24.0)
                        Text("1 week").tag(168.0)
                    }
                    .onChange(of: model.windowHours) { model.regroup() }
                } footer: {
                    Text("Around 0.90 and up: near-duplicates and bursts. Around 0.75: same scene or subject.")
                }
                Section {
                    if model.isGrouping {
                        HStack { ProgressView(); Text("Grouping…").foregroundStyle(.secondary) }
                    }
                    ForEach(model.groups) { group in
                        NavigationLink(value: group) { GroupRow(group: group) }
                    }
                } header: {
                    Text("\(model.groups.count) groups · \(model.groups.reduce(0) { $0 + $1.assetIds.count }) photos")
                }
            }
            .navigationTitle("Similar photos")
            .navigationDestination(for: PhotoGroup.self) { GroupDetailView(group: $0) }
            .navigationDestination(for: SimilarTarget.self) { SimilarView(assetId: $0.id) }
            .onAppear { if model.groups.isEmpty && model.embedded > 1 { model.regroup() } }
        }
    }
}

struct GroupRow: View {
    let group: PhotoGroup

    var body: some View {
        HStack(spacing: 4) {
            ForEach(group.assetIds.prefix(4), id: \.self) { id in
                Thumbnail(assetId: id).frame(width: 60, height: 60)
            }
            Spacer()
            Text("\(group.assetIds.count)").font(.headline).foregroundStyle(.secondary)
        }
    }
}

struct SimilarTarget: Hashable { let id: String }

struct GroupDetailView: View {
    let group: PhotoGroup
    @EnvironmentObject var model: AppModel
    @State private var selecting = false
    @State private var selected: Set<String> = []
    @State private var preview: SimilarTarget?

    var body: some View {
        ScrollView {
            PhotoGrid(ids: group.assetIds, selecting: selecting, selected: $selected) { id in
                preview = SimilarTarget(id: id)
            }
        }
        .navigationTitle("\(group.assetIds.count) photos")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button(selecting ? "Done" : "Select") { selecting.toggle(); selected = [] }
            }
            if selecting {
                ToolbarItem(placement: .bottomBar) {
                    Button("Delete \(selected.count)", role: .destructive) {
                        let ids = Array(selected)
                        Task { await model.delete(ids); selected = []; selecting = false }
                    }
                    .disabled(selected.isEmpty)
                }
                ToolbarItem(placement: .bottomBar) {
                    Button("Keep newest only") {
                        selected = Set(group.assetIds.dropFirst())
                    }
                }
            }
        }
        .sheet(item: $preview) { target in PreviewView(assetId: target.id) }
    }
}

extension SimilarTarget: Identifiable {}

struct PhotoGrid: View {
    let ids: [String]
    var scores: [String: Float] = [:]
    var selecting = false
    @Binding var selected: Set<String>
    var onTap: (String) -> Void

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 105), spacing: 2)], spacing: 2) {
            ForEach(ids, id: \.self) { id in
                Thumbnail(assetId: id)
                    .overlay(alignment: .topTrailing) {
                        if selecting {
                            Image(systemName: selected.contains(id) ? "checkmark.circle.fill" : "circle")
                                .symbolRenderingMode(.palette)
                                .foregroundStyle(.white, .blue)
                                .font(.title3).padding(4)
                        }
                    }
                    .overlay(alignment: .bottomLeading) {
                        if let s = scores[id] {
                            Text("\(s, specifier: "%.2f")").font(.caption2.bold())
                                .padding(.horizontal, 4).background(.black.opacity(0.5))
                                .foregroundStyle(.white).padding(3)
                        }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture {
                        if selecting {
                            if selected.contains(id) { selected.remove(id) } else { selected.insert(id) }
                        } else {
                            onTap(id)
                        }
                    }
            }
        }
    }
}

struct PreviewView: View {
    let assetId: String
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            VStack {
                AssetPreview(asset: model.asset(assetId))
                NavigationLink("Find similar photos") { SimilarView(assetId: assetId) }
                    .buttonStyle(.borderedProminent).padding()
            }
            .toolbar { Button("Close") { dismiss() } }
        }
    }
}

struct SimilarView: View {
    let assetId: String
    @EnvironmentObject var model: AppModel
    @State private var results: [(id: String, score: Float)] = []
    @State private var loading = true
    @State private var none: Set<String> = []
    @State private var preview: SimilarTarget?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Thumbnail(assetId: assetId).frame(width: 140, height: 140).padding(.horizontal)
                if loading {
                    HStack { ProgressView(); Text("Searching…").foregroundStyle(.secondary) }.padding(.horizontal)
                } else if results.isEmpty {
                    Text(model.embedded == 0 ? "Embed your library first (Index tab)." : "No similar photos found.")
                        .foregroundStyle(.secondary).padding(.horizontal)
                }
                PhotoGrid(ids: results.map(\.id),
                          scores: Dictionary(results.map { ($0.id, $0.score) }, uniquingKeysWith: { a, _ in a }),
                          selected: $none) { id in preview = SimilarTarget(id: id) }
            }
        }
        .navigationTitle("Similar")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: assetId) {
            loading = true
            results = await model.similar(to: assetId)
            loading = false
        }
        .sheet(item: $preview) { target in PreviewView(assetId: target.id) }
    }
}

// MARK: - Search tab

struct SearchView: View {
    @EnvironmentObject var model: AppModel
    @State private var pick: PhotosPickerItem?
    @State private var target: SimilarTarget?

    var body: some View {
        NavigationStack {
            Group {
                if let target {
                    SimilarView(assetId: target.id)
                } else {
                    ContentUnavailableView {
                        Label("Find similar photos", systemImage: "photo.stack")
                    } description: {
                        Text("Pick any photo from your library. You can also share a photo from the Photos app to ImgSim.")
                    } actions: {
                        picker.buttonStyle(.borderedProminent)
                    }
                }
            }
            .navigationTitle("Search")
            .toolbar { if target != nil { picker } }
            .onChange(of: pick) {
                if let id = pick?.itemIdentifier { target = SimilarTarget(id: id) }
            }
        }
    }

    private var picker: some View {
        PhotosPicker(selection: $pick, matching: .images, photoLibrary: .shared()) {
            Label("Pick a photo", systemImage: "photo.badge.magnifyingglass")
        }
    }
}

struct Thumbnail: View {
    let assetId: String
    @EnvironmentObject var model: AppModel

    var body: some View {
        AssetThumbnail(asset: model.asset(assetId))
    }
}
