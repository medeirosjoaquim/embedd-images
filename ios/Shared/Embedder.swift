import CoreGraphics
import CoreML
import Vision

/// Runs the bundled DINOv2-small Core ML model (Neural Engine when available).
/// Input: any CGImage (scaled + center-cropped to 224x224). Output: unit-length 384-d vector.
final class Embedder {
    private let model: MLModel
    private let constraint: MLImageConstraint

    enum EmbedderError: Error { case modelMissing, badModel, badOutput }

    init() throws {
        guard let url = Bundle.main.url(forResource: "DINOv2Small", withExtension: "mlmodelc") else {
            throw EmbedderError.modelMissing
        }
        let config = MLModelConfiguration()
        config.computeUnits = .all
        model = try MLModel(contentsOf: url, configuration: config)
        guard let c = model.modelDescription.inputDescriptionsByName["image"]?.imageConstraint else {
            throw EmbedderError.badModel
        }
        constraint = c
    }

    func embed(_ images: [CGImage]) throws -> [[Float]] {
        guard !images.isEmpty else { return [] }
        let options: [MLFeatureValue.ImageOption: Any] = [
            .cropAndScale: VNImageCropAndScaleOption.centerCrop.rawValue,
        ]
        let providers: [MLFeatureProvider] = try images.map { cg in
            let value = try MLFeatureValue(cgImage: cg, constraint: constraint, options: options)
            return try MLDictionaryFeatureProvider(dictionary: ["image": value])
        }
        let out = try model.predictions(from: MLArrayBatchProvider(array: providers), options: MLPredictionOptions())
        return try (0..<out.count).map { i in
            guard let arr = out.features(at: i).featureValue(for: "embedding")?.multiArrayValue else {
                throw EmbedderError.badOutput
            }
            return Self.normalized(Self.floats(arr))
        }
    }

    private static func floats(_ arr: MLMultiArray) -> [Float] {
        let n = arr.count
        var v = [Float](repeating: 0, count: n)
        switch arr.dataType {
        case .float32:
            arr.withUnsafeBufferPointer(ofType: Float.self) { p in for i in 0..<n { v[i] = p[i] } }
        case .float16:
            arr.withUnsafeBufferPointer(ofType: Float16.self) { p in for i in 0..<n { v[i] = Float(p[i]) } }
        default:
            for i in 0..<n { v[i] = arr[i].floatValue }
        }
        return v
    }

    private static func normalized(_ v: [Float]) -> [Float] {
        let norm = v.reduce(0) { $0 + $1 * $1 }.squareRoot()
        return norm > 0 ? v.map { $0 / norm } : v
    }
}
