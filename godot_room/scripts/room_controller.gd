extends Node2D
## SovereignStoryWeaver Virtual Reading Room Controller (WO-002)
## Driven solely by Kotlin StoryWeaverBridge signals; never owns book data or audio.
## Signals (Kotlin StoryWeaverGodotPlugin):
##   on_mood_changed(preset_json)          -> 3 s parallel lighting/weather tween
##   on_voice_amplitude(rms)               -> companion orb pulse
##   on_companion_state_changed(state)     -> IDLE/NARRATING/LISTENING/THINKING visuals
##   on_thermal_mode(fps_cap, no_particles)-> Engine.max_fps cap + particle kill-switch
## Inbound: requestVoiceTurn() forwarded when the companion orb is tapped.

@onready var desk_lamp: PointLight2D = get_node_or_null("DeskLamp/Light")
@onready var lamp_glow: Sprite2D = get_node_or_null("DeskLamp/Glow")
@onready var rain_fx: GPUParticles2D = get_node_or_null("Window/RainParticles")
@onready var companion_orb: Node2D = get_node_or_null("CompanionOrb")
@onready var orb_sprite: Sprite2D = get_node_or_null("CompanionOrb/Sprite")

var _bridge: Object = null
var _current_weather: String = "clear"
var _particles_disabled: bool = false
var _companion_state: String = "IDLE"
var _pulse_time: float = 0.0

const ORB_TAP_RADIUS: float = 80.0
const ORB_COLORS: Dictionary = {
	"IDLE": Color(1.0, 0.85, 0.62, 0.9),
	"NARRATING": Color(1.0, 0.72, 0.38, 1.0),
	"LISTENING": Color(0.62, 0.82, 1.0, 1.0),
	"THINKING": Color(0.82, 0.72, 1.0, 1.0),
}

func _ready() -> void:
	Engine.max_fps = 30
	if Engine.has_singleton("StoryWeaverBridge"):
		_bridge = Engine.get_singleton("StoryWeaverBridge")
		_bridge.connect("on_mood_changed", Callable(self, "_on_mood_changed"))
		_bridge.connect("on_voice_amplitude", Callable(self, "_on_voice_amplitude"))
		_bridge.connect("on_companion_state_changed", Callable(self, "_on_companion_state_changed"))
		_bridge.connect("on_thermal_mode", Callable(self, "_on_thermal_mode"))
	_apply_companion_state()

func _process(delta: float) -> void:
	_pulse_time += delta
	if companion_orb == null:
		return
	# State-driven breathing pulse layered under the voice-RMS scale response.
	var target: float = 1.0
	match _companion_state:
		"NARRATING":
			target = 1.0 + sin(_pulse_time * 6.0) * 0.06
		"THINKING":
			target = 1.0 + sin(_pulse_time * 2.5) * 0.045
		"LISTENING":
			target = 1.08
	companion_orb.scale = companion_orb.scale.lerp(Vector2.ONE * target, 0.12)

func _on_mood_changed(preset_json: String) -> void:
	var parsed = JSON.parse_string(preset_json)
	if typeof(parsed) != TYPE_DICTIONARY:
		return
	_current_weather = String(parsed.get("weather", "clear"))
	var tween := create_tween().set_parallel(true)
	if desk_lamp != null:
		var target_color := Color(parsed.get("light_hex", "#ffcf87"))
		tween.tween_property(desk_lamp, "color", target_color, 3.0)
		tween.tween_property(desk_lamp, "energy", float(parsed.get("energy", 1.1)), 3.0)
	if lamp_glow != null:
		var glow_color := Color(parsed.get("light_hex", "#ffcf87"))
		glow_color.a = 0.5
		tween.tween_property(lamp_glow, "modulate", glow_color, 3.0)
	_update_rain_emitting()

func _on_voice_amplitude(rms: float) -> void:
	if companion_orb == null:
		return
	var target_scale := 1.0 + clampf(rms * 0.35, 0.0, 0.25)
	companion_orb.scale = companion_orb.scale.lerp(Vector2.ONE * target_scale, 0.25)

func _on_companion_state_changed(state: String) -> void:
	_companion_state = state.to_upper()
	_apply_companion_state()

func _apply_companion_state() -> void:
	var color: Color = ORB_COLORS.get(_companion_state, ORB_COLORS["IDLE"])
	if orb_sprite != null:
		orb_sprite.modulate = color

func _on_thermal_mode(fps_cap: int, disable_particles: bool) -> void:
	Engine.max_fps = maxi(fps_cap, 1)
	_particles_disabled = disable_particles
	_update_rain_emitting()

func _update_rain_emitting() -> void:
	if rain_fx != null:
		rain_fx.emitting = (_current_weather == "rain") and not _particles_disabled

func _input(event: InputEvent) -> void:
	if companion_orb == null or _bridge == null:
		return
	var tapped := false
	var tap_pos := Vector2.ZERO
	if event is InputEventScreenTouch:
		var touch := event as InputEventScreenTouch
		if touch.pressed:
			tapped = true
			tap_pos = touch.position
	elif event is InputEventMouseButton:
		var mouse := event as InputEventMouseButton
		if mouse.pressed and mouse.button_index == MOUSE_BUTTON_LEFT:
			tapped = true
			tap_pos = mouse.position
	if not tapped:
		return
	# InputEvent positions are viewport coords; stretch mode keeps them aligned
	# with canvas coords for the orb hit test.
	if tap_pos.distance_to(companion_orb.global_position) <= ORB_TAP_RADIUS:
		if _bridge.has_method("requestVoiceTurn"):
			_bridge.call("requestVoiceTurn")
