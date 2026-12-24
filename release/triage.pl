#!/usr/bin/perl
# Read a service log and name the most likely root cause of a failed deployment.
use strict;
use warnings;

my @rules = (
    [ database_host   => qr/UnknownHostException|Connection to \S+ refused\. Check that the hostname/ ],
    [ database_login  => qr/password authentication failed/ ],
    [ port_in_use     => qr/Port \d+ was already in use|Address already in use/ ],
    [ out_of_memory   => qr/OutOfMemoryError/ ],
    [ kafka_unreachable => qr/Connection to node -?\d+ \(\S+\) could not be established|No resolvable bootstrap/ ],
);

my (%hits, %first);
while (my $line = <>) {
    for my $rule (@rules) {
        my ($name, $re) = @$rule;
        next unless $line =~ $re;
        $hits{$name}++;
        unless (exists $first{$name}) {
            chomp(my $text = $line);
            $first{$name} = substr($text, 0, 200);
        }
    }
}

# Rules are listed most specific first, so the first one that matched wins.
for my $rule (@rules) {
    my $name = $rule->[0];
    next unless $hits{$name};
    print "cause=$name count=$hits{$name}\nfirst: $first{$name}\n";
    exit 0;
}
print "cause=unknown\n";
exit 1;
