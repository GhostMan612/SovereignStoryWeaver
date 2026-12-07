extends Node2D
## SovereignStoryWeaver Virtual Reading Room Controller
## Driven solely by Kotlin StoryWeaverBridge signals; never owns book data or audio.

@onready var desk_lamp: PointLight2D = get_node_or_null("DeskLamp/Light")
@onready var rain_fx: GPUParticles2D = get_node_or_null("Window/RainParticles")
@onready var companion_orb: Node2D = get_node_or_null("CompanionOrb")

var _bridge: Object = null

func _ready() -> void:
	Engine.max_fps = 30
	if Engine.has_singleton("StoryWeaverBridge"):
		_bridge = Engine.get_singleton("StoryWeaverBridge")
		_bridge.connect("on_mood_changed", Callable(self, "_on_mood_changed"))
		_bridge.connect("on_voice_amplitude", Callable(self, "_on_voice_amplitude"))

func _on_mood_changed(preset_json: String) -> void:
	var parsed = JSON.parse_string(preset_json)
	if typeof(parsed) != TYPE_DICTIONARY:
		return
	var tween := create_tween().set_parallel(true)
	if desk_lamp != null:
		var target_color := Color(parsed.get("light_hex", "#ffcf87"))
		tween.tween_property(desk_lamp, "color", target_color, 3.0)
		tween.tween_property(desk_lamp, "energy", float(parsed.get("energy", 1.1)), 3.0)
	if rain_fx != null:
		rain_fx.emitting = (parsed.get("weather", "clear") == "rain")

func _on_voice_amplitude(rms: float) -> void:
	if companion_orb == null:
		return
	var target_scale := 1.0 + clampf(rms * 0.35, 0.0, 0.25)
	companion_orb.scale = companion_orb.scale.lerp(Vector2.ONE * target_scale, 0.25)
