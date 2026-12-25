package status

import (
	"bufio"
	"bytes"
	"errors"
	"io"
	"io/fs"
	"os"
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/logio"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
)

var rotationSuffixes = [...]string{"", ".1", ".2", ".3"}

func feedRotationChain(ls *LogState, marker string, l config.Layout) error {
	for i := len(rotationSuffixes) - 1; i >= 0; i-- {
		found, err := feedFromMarker(ls, marker, l.LogFile+rotationSuffixes[i])
		if err != nil {
			return err
		}
		if found {
			for j := i - 1; j >= 0; j-- {
				if err := feedWholeFile(ls, l.LogFile+rotationSuffixes[j]); err != nil {
					return err
				}
			}
			return nil
		}
	}
	return nil
}

func feedFromMarker(ls *LogState, marker, path string) (bool, error) {
	f, err := logio.OpenForRead(path)
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return false, nil
		}
		return false, err
	}
	defer f.Close()
	started := false
	err = forEachLine(f, func(line string) {
		if !started {
			if !strings.Contains(line, marker) {
				return
			}
			started = true
		}
		ls.Feed(line)
	})
	if err != nil {
		return false, err
	}
	return started, nil
}

func feedWholeFile(ls *LogState, path string) error {
	f, err := logio.OpenForRead(path)
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return nil
		}
		return err
	}
	defer f.Close()
	return forEachLine(f, func(line string) { ls.Feed(line) })
}

func forEachLine(f *os.File, fn func(line string)) error {
	r := bufio.NewReader(f)
	for {
		line, rerr := r.ReadString('\n')
		if len(line) > 0 {
			fn(strings.TrimSuffix(line, "\n"))
		}
		if rerr != nil {
			if errors.Is(rerr, io.EOF) {
				return nil
			}
			return rerr
		}
	}
}

type logTailer struct {
	path string

	offset int64

	ls *LogState
}

func newLogTailer(runID string, l config.Layout) (*logTailer, error) {
	marker := runstate.MarkerPrefix + runID
	t := &logTailer{
		path: l.LogFile,
		ls:   NewLogState(marker),
	}
	if err := feedRotationChain(t.ls, marker, l); err != nil {
		return nil, err
	}
	size, err := fileSize(t.path)
	if err != nil {
		return nil, err
	}
	t.offset = size
	return t, nil
}

func (t *logTailer) poll() error {
	st, err := os.Stat(t.path)
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			t.offset = 0
			return nil
		}
		return err
	}
	if st.Size() < t.offset {
		t.offset = 0
	}
	if st.Size() == t.offset {
		return nil
	}
	f, err := logio.OpenForRead(t.path)
	if err != nil {
		return err
	}
	defer f.Close()
	if _, err := f.Seek(t.offset, io.SeekStart); err != nil {
		return err
	}
	data, err := io.ReadAll(f)
	if err != nil {
		return err
	}
	if nl := bytes.LastIndexByte(data, '\n'); nl >= 0 {
		for _, line := range strings.Split(string(data[:nl+1]), "\n") {
			t.ls.Feed(line)
		}
		t.offset += int64(nl) + 1
	}
	return nil
}

func fileSize(path string) (int64, error) {
	st, err := os.Stat(path)
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return 0, nil
		}
		return 0, err
	}
	return st.Size(), nil
}
