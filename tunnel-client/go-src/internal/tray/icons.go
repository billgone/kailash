package tray

import (
	"embed"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

var iconAssets embed.FS

func IconFor(c Color) []byte {
	var filename string
	switch c {
	case Red:
		filename = "tray-red@2x.png"
	case Yellow:
		filename = "tray-yellow@2x.png"
	case Green:
		filename = "tray-green@2x.png"
	default:
		panic(i18n.Trf("tray: IconFor received an unknown color %d", c))
	}

	path := "assets/" + filename
	icon, err := iconAssets.ReadFile(path)
	if err != nil {
		panic(i18n.Errorf("tray: failed to read embedded icon %s: %v", path, err))
	}
	return icon
}
