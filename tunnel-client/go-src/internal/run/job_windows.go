//go:build windows

package run

import (
	"unsafe"

	"golang.org/x/sys/windows"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

func createKillOnCloseJob() (windows.Handle, error) {
	job, err := windows.CreateJobObject(nil, nil)
	if err != nil {
		return 0, i18n.Errorf("create Job Object: %w", err)
	}
	var info windows.JOBOBJECT_EXTENDED_LIMIT_INFORMATION
	info.BasicLimitInformation.LimitFlags = windows.JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
	if _, err := windows.SetInformationJobObject(job, windows.JobObjectExtendedLimitInformation,
		uintptr(unsafe.Pointer(&info)), uint32(unsafe.Sizeof(info))); err != nil {
		windows.CloseHandle(job)
		return 0, i18n.Errorf("set KILL_ON_JOB_CLOSE on Job Object: %w", err)
	}
	return job, nil
}

func assignChildToJob(job windows.Handle, pid int) error {
	child, err := windows.OpenProcess(windows.PROCESS_SET_QUOTA|windows.PROCESS_TERMINATE, false, uint32(pid))
	if err != nil {
		return i18n.Errorf("open child process %d: %w", pid, err)
	}
	defer windows.CloseHandle(child)
	if err := windows.AssignProcessToJobObject(job, child); err != nil {
		return i18n.Errorf("assign child process %d to Job Object: %w", pid, err)
	}
	return nil
}
