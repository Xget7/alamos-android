read_job() {
  read -r _ job_script job_record job_watch job_reserve job_out job_out_target job_lunch \
    < <(awk -v job="$1" '$1 == job' "$(dirname "${BASH_SOURCE[0]}")/jobs.txt") || return 1
  test "$job_out_target" != - || job_out_target=''
}
