package tray

import (
	"bytes"
	"encoding/json"
	"errors"
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

type Runner interface {
	Run(args []string, stdin []byte) (code int, stdout []byte, err error)
}

type Client struct {
	Run Runner
}

type ConfigureInput struct {
	Server     string
	User       string
	Password   string
	SocksPort  int
	ExtraDials []string
}

type ConfigureResult struct {
	ConfigSaved bool   `json:"configSaved"`
	Restarted   bool   `json:"restarted"`
	FailStep    string `json:"failStep"`
	Err         string `json:"error"`
}

type CheckResult struct {
	Valid     bool   `json:"valid"`
	Reachable bool   `json:"reachable"`
	Error     string `json:"error"`
}

type configureJSON struct {
	Server           string   `json:"server"`
	User             string   `json:"user"`
	Password         string   `json:"password"`
	SocksPort        int      `json:"socksPort"`
	ExtraDialTargets []string `json:"extraDialTargets,omitempty"`
}

func requiredJSONField[T any](fields map[string]json.RawMessage, name string) (T, error) {
	var zero T
	raw, ok := fields[name]
	if !ok || bytes.Equal(bytes.TrimSpace(raw), []byte("null")) {
		return zero, i18n.Errorf("broken contract: field is missing or null: %s", name)
	}
	var value T
	if err := json.Unmarshal(raw, &value); err != nil {
		return zero, i18n.Errorf("broken contract: field %s has an invalid type: %w", name, err)
	}
	return value, nil
}

func decodeConfigureResult(data []byte) (ConfigureResult, error) {
	var fields map[string]json.RawMessage
	if err := decodeJSONObject(data, &fields); err != nil {
		return ConfigureResult{}, err
	}
	configSaved, err := requiredJSONField[bool](fields, "configSaved")
	if err != nil {
		return ConfigureResult{}, err
	}
	restarted, err := requiredJSONField[bool](fields, "restarted")
	if err != nil {
		return ConfigureResult{}, err
	}
	failStep, err := requiredJSONField[string](fields, "failStep")
	if err != nil {
		return ConfigureResult{}, err
	}
	message, err := requiredJSONField[string](fields, "error")
	if err != nil {
		return ConfigureResult{}, err
	}
	return ConfigureResult{
		ConfigSaved: configSaved,
		Restarted:   restarted,
		FailStep:    failStep,
		Err:         message,
	}, nil
}

func decodeCheckResult(data []byte) (CheckResult, error) {
	var fields map[string]json.RawMessage
	if err := decodeJSONObject(data, &fields); err != nil {
		return CheckResult{}, err
	}
	valid, err := requiredJSONField[bool](fields, "valid")
	if err != nil {
		return CheckResult{}, err
	}
	reachable, err := requiredJSONField[bool](fields, "reachable")
	if err != nil {
		return CheckResult{}, err
	}
	message, err := requiredJSONField[string](fields, "error")
	if err != nil {
		return CheckResult{}, err
	}
	return CheckResult{
		Valid:     valid,
		Reachable: reachable,
		Error:     message,
	}, nil
}

func (c *Client) Configure(in ConfigureInput) (ConfigureResult, error) {
	code, stdout, runErr := c.run([]string{"configure", "--stdin"}, in, in.Password, true)
	if code < 0 || code > 23 || (code > 0 && code < 20) || (code == 0 && runErr != nil) {
		return ConfigureResult{}, errors.New(redact(unexpectedExit("configure", code, stdout, runErr).Error(), in.Password))
	}
	result, err := decodeConfigureResult(stdout)
	if err != nil {
		return ConfigureResult{}, errors.New(redact(invalidJSONOutput("configure", err, runErr).Error(), in.Password))
	}
	result.Err = redact(result.Err, in.Password)
	return result, nil
}

func (c *Client) Check(in ConfigureInput) (CheckResult, error) {
	code, stdout, runErr := c.run([]string{"check", "--stdin"}, in, in.Password, true)
	if (code != 0 && code != 20 && code != 24) || (code == 0 && runErr != nil) {
		return CheckResult{}, errors.New(redact(unexpectedExit("check", code, stdout, runErr).Error(), in.Password))
	}
	result, err := decodeCheckResult(stdout)
	if err != nil {
		return CheckResult{}, errors.New(redact(invalidJSONOutput("check", err, runErr).Error(), in.Password))
	}
	result.Error = redact(result.Error, in.Password)
	return result, nil
}

func (c *Client) Start() error {
	return c.control("start")
}

func (c *Client) Stop() error {
	return c.control("stop")
}

func (c *Client) Restart() error {
	return c.control("restart")
}

func (c *Client) AutostartEnabled() (bool, error) {
	code, stdout, runErr := c.run([]string{"autostart"}, ConfigureInput{}, "", false)
	if runErr != nil && code < 0 {
		return false, runErr
	}
	if code != 0 {
		return false, unexpectedExit("autostart", code, stdout, runErr)
	}
	switch strings.TrimSpace(string(stdout)) {
	case "on":
		return true, nil
	case "off":
		return false, nil
	default:
		return false, i18n.Errorf("unexpected autostart output: %q", strings.TrimSpace(string(stdout)))
	}
}

func (c *Client) SetAutostart(on bool) error {
	arg := "off"
	if on {
		arg = "on"
	}
	code, stdout, err := c.run([]string{"autostart", arg}, ConfigureInput{}, "", false)
	if err != nil && code < 0 {
		return err
	}
	if code != 0 {
		return unexpectedExit("autostart", code, stdout, err)
	}
	return err
}

func (c *Client) control(command string) error {
	code, stdout, err := c.run([]string{command}, ConfigureInput{}, "", false)
	if err != nil && code < 0 {
		return err
	}
	if code != 0 {
		return unexpectedExit(command, code, stdout, err)
	}
	return err
}

func (c *Client) run(args []string, in ConfigureInput, password string, withStdin bool) (int, []byte, error) {
	if c.Run == nil {
		return -1, nil, i18n.Errorf("no CLI Runner configured")
	}
	var stdin []byte
	if withStdin {
		var err error
		stdin, err = json.Marshal(configureJSON{
			Server:           in.Server,
			User:             in.User,
			Password:         in.Password,
			SocksPort:        in.SocksPort,
			ExtraDialTargets: in.ExtraDials,
		})
		if err != nil {
			return -1, nil, i18n.Errorf("serialize CLI stdin: %w", err)
		}
	}
	code, stdout, err := c.Run.Run(args, stdin)
	if err != nil {
		err = errors.New(redact(err.Error(), password))
	}
	return code, stdout, err
}

func decodeJSONObject(data []byte, target any) error {
	trimmed := bytes.TrimSpace(data)
	if len(trimmed) < 2 || trimmed[0] != '{' || trimmed[len(trimmed)-1] != '}' {
		return i18n.Errorf("output is not a JSON object")
	}
	return json.Unmarshal(trimmed, target)
}

func invalidJSONOutput(command string, decodeErr, runErr error) error {
	if runErr != nil {
		return i18n.Errorf("invalid JSON in %s output: %w; %v", command, decodeErr, runErr)
	}
	return i18n.Errorf("invalid JSON in %s output: %w", command, decodeErr)
}

func unexpectedExit(command string, code int, stdout []byte, runErr error) error {
	parts := make([]string, 0, 3)
	if runErr != nil {
		parts = append(parts, strings.TrimSpace(runErr.Error()))
	}
	if output := strings.TrimSpace(string(stdout)); output != "" {
		parts = append(parts, i18n.Tr("stdout: ")+output)
	}
	detail := strings.Join(parts, "；")
	if detail == "" {
		detail = i18n.Tr("no error output")
	}
	return i18n.Errorf("CLI %s exited unexpectedly with code %d: %s", command, code, detail)
}

func redact(text, password string) string {
	if password == "" {
		return text
	}
	text = strings.ReplaceAll(text, password, "***")
	encoded, err := json.Marshal(password)
	if err == nil {
		quoted := string(encoded[1 : len(encoded)-1])
		if quoted != password {
			text = strings.ReplaceAll(text, quoted, "***")
		}
	}
	return text
}
