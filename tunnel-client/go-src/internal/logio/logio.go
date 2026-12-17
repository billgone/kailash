package logio

import (
	"io"
	"os"
)

func ReadFile(path string) ([]byte, error) {
	f, err := OpenForRead(path)
	if err != nil {
		return nil, err
	}
	defer func() { _ = f.Close() }()
	return io.ReadAll(f)
}

func OpenForRead(path string) (*os.File, error) {
	return openForRead(path)
}
